package org.enrollcheck.core.knowledge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.OrgId;

/**
 * Policy chunks as {@code :PolicyChunk} nodes in Neo4j, keyed {@code orgId|chunkId}, a separate label from the shared
 * {@code :RegulationChunk}s (KR-05, KL-06). Only POLICY named queries write here, each with the organization id.
 * Search is exact cosine over the organization's own chunks ({@link NamedQuery#SEARCH_POLICIES}), which needs no
 * vector index.
 */
public final class Neo4jPolicyIndex implements PolicyIndex {

  static final int BATCH = 100;

  private final Neo4jGraph graph;
  private final Embedder embedder;

  public Neo4jPolicyIndex(Neo4jGraph graph, Embedder embedder) {
    this.graph = graph;
    this.embedder = embedder;
  }

  /** Creates the key constraint of policy chunks, if missing. */
  public void ensureSchema() {
    graph.schema(NamedQuery.SCHEMA_POLICY_CHUNK_KEY);
  }

  @Override
  public void index(OrgId orgId, String pluginId, String documentId, PolicyChunker.Result result) {
    PassageScope.checkDocumentId(documentId);
    Map<String, Passage> passages = new HashMap<>();
    for (Passage p : result.passages()) {
      if (!PassageScope.documentIdOf(p.chunkId()).equals(documentId)) {
        throw new IllegalArgumentException("passage " + p.chunkId() + " is not of document " + documentId);
      }
      passages.put(p.chunkId(), p);
    }
    List<Chunk> chunks = result.chunks();
    for (int from = 0; from < chunks.size(); from += BATCH) {
      List<Chunk> batch = chunks.subList(from, Math.min(chunks.size(), from + BATCH));
      List<float[]> vectors = embedder.embedAll(batch.stream().map(Chunk::embeddingText).toList());
      List<Map<String, Object>> rows = new ArrayList<>();
      for (int i = 0; i < batch.size(); i++) {
        Chunk c = batch.get(i);
        Passage p = passages.get(c.passageId());
        if (p == null) {
          throw new IllegalArgumentException("chunk " + c.chunkId() + " has no passage");
        }
        Map<String, Object> row = new HashMap<>();
        row.put("chunkId", c.chunkId());
        row.put("passageId", c.passageId());
        row.put("section", c.section());
        row.put("source", p.source());
        row.put("text", c.text());
        row.put("passageText", p.text());
        row.put("seq", (long) c.seq());
        row.put("embedding", toList(vectors.get(i)));
        rows.add(row);
      }
      graph.write(NamedQuery.UPSERT_POLICY_CHUNKS, Map.of("orgId", orgId.toString(), "pluginId", pluginId,
          "documentId", documentId, "chunks", rows, "embeddingModel", embedder.modelId()));
    }
    graph.write(NamedQuery.DELETE_STALE_POLICY_CHUNKS, Map.of("orgId", orgId.toString(), "documentId", documentId,
        "chunkIds", chunks.stream().map(Chunk::chunkId).toList()));
  }

  @Override
  public void remove(OrgId orgId, String documentId) {
    graph.write(NamedQuery.DELETE_POLICY_DOCUMENT, Map.of("orgId", orgId.toString(), "documentId", documentId));
  }

  @Override
  public int chunkCount(OrgId orgId, String documentId) {
    var rows = graph.read(NamedQuery.COUNT_POLICY_CHUNKS, Map.of("orgId", orgId.toString(), "documentId", documentId));
    return rows.isEmpty() ? 0 : ((Number) rows.get(0).values().get("chunks")).intValue();
  }

  static List<Double> toList(float[] v) {
    List<Double> out = new ArrayList<>(v.length);
    for (float f : v) {
      out.add((double) f);
    }
    return out;
  }
}
