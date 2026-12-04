package org.enrollcheck.core.knowledge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.util.Json;

/**
 * The knowledge store on Neo4j (SPEC section 6): vector search over ingested regulation chunks and
 * the named graph queries, for one plugin. Calls block; the Retriever runs them on the blocking
 * dispatcher (NFR-05). The corpus must have been ingested first ({@link CorpusIngestor}).
 */
public final class Neo4jKnowledgeStore implements KnowledgeStore {

  /** Vector candidates per requested hit: room for other plugins' chunks and split passages. */
  static final int CANDIDATES_PER_HIT = 10;
  static final int MIN_CANDIDATES = 50;

  private final Neo4jGraph graph;
  private final Embedder embedder;
  private final EnrollCheckPlugin plugin;

  public Neo4jKnowledgeStore(Neo4jGraph graph, Embedder embedder, EnrollCheckPlugin plugin) {
    this.graph = graph;
    this.embedder = embedder;
    this.plugin = plugin;
  }

  @Override
  public List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds) {
    if (!plugin.id().equals(pluginId)) {
      return List.of();
    }
    return passages(graph.read(NamedQuery.PASSAGES_FOR_REQUIREMENTS,
        Map.of("pluginId", pluginId, "requirementIds", List.copyOf(requirementIds))), 1.0);
  }

  @Override
  public List<ScoredPassage> search(String pluginId, String text, int k) {
    if (!plugin.id().equals(pluginId) || k <= 0 || text == null || text.isBlank()) {
      return List.of();
    }
    float[] vector = embedder.embed(text);
    List<Double> embedding = new ArrayList<>(vector.length);
    for (float f : vector) {
      embedding.add((double) f);
    }
    var rows = graph.read(NamedQuery.SEARCH_REGULATIONS, Map.of(
        "pluginId", pluginId, "embedding", embedding,
        "candidates", (long) Math.max(MIN_CANDIDATES, k * CANDIDATES_PER_HIT), "k", (long) k));
    return passages(rows, Double.NaN);
  }

  @Override
  public List<ScoredPassage> neighbors(String pluginId, String chunkId) {
    if (!plugin.id().equals(pluginId)) {
      return List.of();
    }
    return passages(graph.read(NamedQuery.PASSAGE_NEIGHBORS, Map.of("pluginId", pluginId, "chunkId", chunkId)), 0);
  }

  @Override
  public void loadPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet, Set<String> applicableRequirementIds) {
    if (!plugin.id().equals(packet.pluginId())) {
      throw new IllegalArgumentException("packet " + packet.packetId() + " is for " + packet.pluginId());
    }
    List<Map<String, Object>> documents = new ArrayList<>();
    for (Document d : packet.documents()) {
      documents.add(Map.of("documentId", d.documentId(), "type", d.declaredType(), "pageCount", (long) d.pages().size()));
    }
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("orgId", orgId.toString());
    params.put("pluginId", plugin.id());
    params.put("packetId", packet.packetId());
    params.put("asOfDate", packet.asOfDate().toString());
    params.put("attributesJson", toJson(packet.attributes()));
    params.put("documents", documents);
    params.put("applicable", List.copyOf(applicableRequirementIds));
    graph.write(NamedQuery.LOAD_PACKET, params);
  }

  @Override
  public List<GraphRow> query(NamedQuery query, Map<String, Object> params) {
    KnowledgeStore.checkToolQuery(query, params);
    if (!plugin.id().equals(params.get("pluginId"))) {
      return List.of();
    }
    return graph.read(query, params);
  }

  /** Rows with chunkId, section, text (and score) as passages; {@code fixedScore} NaN means use the row's. */
  private static List<ScoredPassage> passages(List<GraphRow> rows, double fixedScore) {
    return rows.stream().map(r -> {
      var v = r.values();
      double score = Double.isNaN(fixedScore) ? ((Number) v.get("score")).doubleValue() : fixedScore;
      return new ScoredPassage(new Passage((String) v.get("chunkId"), (String) v.get("section"), (String) v.get("text")),
          score);
    }).toList();
  }

  private static String toJson(Object o) {
    try {
      return Json.mapper().writeValueAsString(o);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
