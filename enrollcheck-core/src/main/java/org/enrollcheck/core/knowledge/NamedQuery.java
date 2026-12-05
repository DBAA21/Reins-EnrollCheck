package org.enrollcheck.core.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

/**
 * Every Cypher statement the system runs (KR-07). Each is a fixed resource under {@code cypher/}
 * with declared parameters; callers pass values only, and {@link #check} rejects missing or extra
 * parameters. Nothing builds Cypher from LLM output, and only {@link Kind#READ} queries marked
 * {@link #toolVisible()} can be reached from a Reviewer tool.
 */
public enum NamedQuery {
  SCHEMA_CHUNK_KEY(Kind.SCHEMA, "schema-chunk-key", Set.of()),
  SCHEMA_REQUIREMENT_KEY(Kind.SCHEMA, "schema-requirement-key", Set.of()),
  SCHEMA_DOCUMENT_TYPE_KEY(Kind.SCHEMA, "schema-document-type-key", Set.of()),
  SCHEMA_PACKET_KEY(Kind.SCHEMA, "schema-packet-key", Set.of()),
  SCHEMA_VECTOR_INDEX(Kind.SCHEMA, "schema-vector-index", Set.of()),

  UPSERT_PLUGIN(Kind.INGEST, "upsert-plugin", Set.of("pluginId")),
  UPSERT_DOCUMENT_TYPES(Kind.INGEST, "upsert-document-types", Set.of("pluginId", "types")),
  UPSERT_REQUIREMENTS(Kind.INGEST, "upsert-requirements", Set.of("pluginId", "requirements")),
  UPSERT_RULES(Kind.INGEST, "upsert-rules", Set.of("pluginId", "rules")),
  UPSERT_CHUNKS(Kind.INGEST, "upsert-chunks", Set.of("pluginId", "chunks", "embeddingModel")),
  DELETE_STALE_CHUNKS(Kind.INGEST, "delete-stale-chunks", Set.of("pluginId", "chunkIds")),
  LINK_NEXT(Kind.INGEST, "link-next", Set.of("pluginId", "pairs")),
  LINK_CITATIONS(Kind.INGEST, "link-citations", Set.of("pluginId", "citations")),

  /** KR-06: the only write a review makes. It never touches regulation nodes (KR-05). */
  LOAD_PACKET(Kind.PACKET, "load-packet",
      Set.of("orgId", "pluginId", "packetId", "asOfDate", "attributesJson", "documents", "applicable")),

  /** TI-04: packet queries take the organization from the session's retriever, never from the model (KR-07). */
  MISSING_DOCUMENTS(Kind.READ, "missing-documents", Set.of("orgId", "pluginId", "packetId"), true),
  REQUIREMENTS_FOR(Kind.READ, "requirements-for", Set.of("orgId", "pluginId", "packetId"), true),
  CITATIONS_FOR(Kind.READ, "citations-for", Set.of("pluginId", "requirementId"), true),
  PASSAGES_FOR_REQUIREMENTS(Kind.READ, "passages-for-requirements", Set.of("pluginId", "requirementIds")),
  SEARCH_REGULATIONS(Kind.READ, "search-regulations", Set.of("pluginId", "embedding", "candidates", "k")),
  PASSAGE_NEIGHBORS(Kind.READ, "passage-neighbors", Set.of("pluginId", "chunkId")),
  COUNT_REGULATION_CHUNKS(Kind.READ, "count-regulation-chunks", Set.of("pluginId")),
  LIST_CHUNK_IDS(Kind.READ, "list-chunk-ids", Set.of("pluginId"));

  /** SCHEMA and INGEST run only from the ingest command; PACKET at packet load; READ anywhere. */
  public enum Kind { SCHEMA, INGEST, PACKET, READ }

  private final Kind kind;
  private final String resource;
  private final Set<String> params;
  private final boolean toolVisible;
  private volatile String cypher;

  NamedQuery(Kind kind, String resource, Set<String> params) {
    this(kind, resource, params, false);
  }

  NamedQuery(Kind kind, String resource, Set<String> params, boolean toolVisible) {
    this.kind = kind;
    this.resource = resource;
    this.params = params;
    this.toolVisible = toolVisible;
  }

  public Kind kind() {
    return kind;
  }

  public Set<String> params() {
    return params;
  }

  /** A read query the Reviewer may call by name, with code filling in every parameter (KR-07). */
  public boolean toolVisible() {
    return toolVisible;
  }

  public String resourcePath() {
    return "cypher/" + resource + ".cypher";
  }

  public String cypher() {
    String c = cypher;
    if (c == null) {
      try (InputStream in = NamedQuery.class.getClassLoader().getResourceAsStream(resourcePath())) {
        if (in == null) {
          throw new IllegalStateException("missing query resource " + resourcePath());
        }
        c = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      cypher = c;
    }
    return c;
  }

  /** Throws unless the given parameter names are exactly the declared ones. */
  public void check(Map<String, ?> values) {
    if (!values.keySet().equals(params)) {
      throw new IllegalArgumentException(name() + " takes parameters " + new java.util.TreeSet<>(params)
          + ", got " + new java.util.TreeSet<>(values.keySet()));
    }
  }
}
