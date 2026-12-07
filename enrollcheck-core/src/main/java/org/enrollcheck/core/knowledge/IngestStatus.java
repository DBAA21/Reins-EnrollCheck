package org.enrollcheck.core.knowledge;

import java.util.Map;

/**
 * Whether a plugin's shared regulations are in Neo4j (KL-06): its chunk and passage counts, read with a named query.
 * Read-only, so the web app can show it and refuse a review without ingesting anything itself; only the ingest command
 * writes the shared corpus (KR-05).
 */
public record IngestStatus(long chunks, long passages) {

  public static final IngestStatus NONE = new IngestStatus(0, 0);

  public boolean ingested() {
    return chunks > 0;
  }

  public static IngestStatus of(Neo4jGraph graph, String pluginId) {
    var rows = graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", pluginId));
    if (rows.isEmpty()) {
      return NONE;
    }
    var v = rows.get(0).values();
    return new IngestStatus(((Number) v.get("chunks")).longValue(), ((Number) v.get("passages")).longValue());
  }
}
