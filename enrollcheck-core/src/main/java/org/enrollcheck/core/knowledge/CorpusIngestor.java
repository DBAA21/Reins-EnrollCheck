package org.enrollcheck.core.knowledge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.Requirement;

/**
 * Writes one plugin's knowledge into Neo4j: its document types, requirements, rules and regulation
 * chunks with embeddings, plus the vector index (KR-01, KR-02). Idempotent: every write is a MERGE
 * on a stable key, and chunks no longer in the corpus are removed, so re-ingesting the same corpus
 * gives the same chunkIds and counts. The ingest command is the only caller (KR-05).
 */
public final class CorpusIngestor {

  static final int BATCH = 100;

  private final Neo4jGraph graph;
  private final Embedder embedder;
  private final Chunker chunker;

  public CorpusIngestor(Neo4jGraph graph, Embedder embedder, Chunker chunker) {
    this.graph = graph;
    this.embedder = embedder;
    this.chunker = chunker;
  }

  public record Report(String pluginId, int documentTypes, int requirements, int rules, int passages, int chunks,
      String embeddingModel) {}

  /**
   * Refuses a session's {@link org.enrollcheck.core.plugin.ScopedPlugin} and any chunkId with the reserved
   * {@code policy:} prefix before writing anything: the shared corpus never carries an organization's policies.
   */
  public Report ingest(EnrollCheckPlugin plugin) {
    if (plugin instanceof org.enrollcheck.core.plugin.ScopedPlugin) {
      throw new IllegalArgumentException("a session's scoped plugin is never ingested into the shared corpus");
    }
    for (Passage p : plugin.corpus().passages()) {
      if (PassageScope.isPolicy(p.chunkId())) {
        throw new IllegalArgumentException("chunk " + p.chunkId() + " uses the reserved prefix "
            + PassageScope.POLICY_PREFIX + "; organization policies are never ingested into the shared corpus");
      }
    }
    String id = plugin.id();
    for (NamedQuery q : NamedQuery.values()) {
      if (q.kind() == NamedQuery.Kind.SCHEMA) {
        graph.schema(q);
      }
    }
    graph.write(NamedQuery.UPSERT_PLUGIN, Map.of("pluginId", id));

    List<Map<String, Object>> types = new ArrayList<>();
    for (DocumentTypeDef t : plugin.requirements().documentTypes()) {
      types.add(Map.of("id", t.id(), "label", t.label(), "fields", t.fields()));
    }
    graph.write(NamedQuery.UPSERT_DOCUMENT_TYPES, Map.of("pluginId", id, "types", types));

    List<Map<String, Object>> reqs = new ArrayList<>();
    List<Map<String, Object>> rules = new ArrayList<>();
    List<Map<String, Object>> citations = new ArrayList<>();
    for (Requirement r : plugin.requirements().requirements()) {
      reqs.add(Map.of("id", r.id(), "description", r.description(), "documentType", r.documentType(),
          "checks", PluginGraph.checkKinds(r), "requires", PluginGraph.requiredTypes(r)));
      List<String> ruleIds = PluginGraph.ruleIds(plugin, r);
      for (int i = 0; i < ruleIds.size(); i++) {
        rules.add(Map.of("requirementId", r.id(), "ruleId", ruleIds.get(i), "order", (long) i));
      }
      for (int i = 0; i < r.citations().size(); i++) {
        citations.add(Map.of("requirementId", r.id(), "passageId", r.citations().get(i), "order", (long) i));
      }
    }
    graph.write(NamedQuery.UPSERT_REQUIREMENTS, Map.of("pluginId", id, "requirements", reqs));
    graph.write(NamedQuery.UPSERT_RULES, Map.of("pluginId", id, "rules", rules));

    Map<String, String> passageText = new LinkedHashMap<>();
    for (Passage p : plugin.corpus().passages()) {
      passageText.put(p.chunkId(), p.text());
    }
    List<Chunk> chunks = chunker.chunk(plugin.corpus());
    for (int from = 0; from < chunks.size(); from += BATCH) {
      List<Chunk> batch = chunks.subList(from, Math.min(chunks.size(), from + BATCH));
      List<float[]> vectors = embedder.embedAll(batch.stream().map(Chunk::embeddingText).toList());
      List<Map<String, Object>> rows = new ArrayList<>();
      for (int i = 0; i < batch.size(); i++) {
        Chunk c = batch.get(i);
        rows.add(Map.of("chunkId", c.chunkId(), "passageId", c.passageId(), "section", c.section(), "text", c.text(),
            "passageText", passageText.get(c.passageId()), "seq", (long) c.seq(), "embedding", toList(vectors.get(i))));
      }
      graph.write(NamedQuery.UPSERT_CHUNKS, Map.of("pluginId", id, "chunks", rows, "embeddingModel", embedder.modelId()));
    }
    graph.write(NamedQuery.DELETE_STALE_CHUNKS,
        Map.of("pluginId", id, "chunkIds", chunks.stream().map(Chunk::chunkId).toList()));

    List<Map<String, Object>> pairs = new ArrayList<>();
    for (int i = 1; i < chunks.size(); i++) {
      Chunk a = chunks.get(i - 1);
      Chunk b = chunks.get(i);
      if (PluginGraph.source(a.passageId()).equals(PluginGraph.source(b.passageId()))) {
        pairs.add(Map.of("from", a.chunkId(), "to", b.chunkId()));
      }
    }
    graph.write(NamedQuery.LINK_NEXT, Map.of("pluginId", id, "pairs", pairs));
    graph.write(NamedQuery.LINK_CITATIONS, Map.of("pluginId", id, "citations", citations));

    return new Report(id, types.size(), reqs.size(), rules.size(), passageText.size(), chunks.size(),
        embedder.modelId());
  }

  private static List<Double> toList(float[] v) {
    List<Double> out = new ArrayList<>(v.length);
    for (float f : v) {
      out.add((double) f);
    }
    return out;
  }
}
