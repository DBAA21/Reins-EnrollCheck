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
  /** Organization policy chunks are their own label, keyed {@code orgId|chunkId} (KR-05, KL-06). */
  SCHEMA_POLICY_CHUNK_KEY(Kind.SCHEMA, "schema-policy-chunk-key", Set.of()),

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

  /**
   * KL-01, KL-02: one organization's policy chunks. Every POLICY query takes the orgId and touches only
   * {@code :PolicyChunk} nodes of that organization, never the shared {@code :RegulationChunk}s.
   */
  UPSERT_POLICY_CHUNKS(Kind.POLICY, "upsert-policy-chunks",
      Set.of("orgId", "pluginId", "documentId", "chunks", "embeddingModel")),
  DELETE_STALE_POLICY_CHUNKS(Kind.POLICY, "delete-stale-policy-chunks", Set.of("orgId", "documentId", "chunkIds")),
  DELETE_POLICY_DOCUMENT(Kind.POLICY, "delete-policy-document", Set.of("orgId", "documentId")),

  /** TI-04: packet queries take the organization from the session's retriever, never from the model (KR-07). */
  MISSING_DOCUMENTS(Kind.READ, "missing-documents", Set.of("orgId", "pluginId", "packetId"), true),
  REQUIREMENTS_FOR(Kind.READ, "requirements-for", Set.of("orgId", "pluginId", "packetId"), true),
  CITATIONS_FOR(Kind.READ, "citations-for", Set.of("pluginId", "requirementId"), true),
  PASSAGES_FOR_REQUIREMENTS(Kind.READ, "passages-for-requirements", Set.of("pluginId", "requirementIds")),
  SEARCH_REGULATIONS(Kind.READ, "search-regulations", Set.of("pluginId", "embedding", "candidates", "k")),
  PASSAGE_NEIGHBORS(Kind.READ, "passage-neighbors", Set.of("pluginId", "chunkId")),
  COUNT_REGULATION_CHUNKS(Kind.READ, "count-regulation-chunks", Set.of("pluginId")),
  LIST_CHUNK_IDS(Kind.READ, "list-chunk-ids", Set.of("pluginId")),
  /**
   * KL-03: exact cosine over one organization's chunks of one plugin, limited to the session's snapshot ids; all three
   * filters apply before ORDER BY and LIMIT, so another organization's chunks can't crowd out valid hits.
   */
  SEARCH_POLICIES(Kind.READ, "search-policies", Set.of("orgId", "pluginId", "allowed", "embedding", "k")),
  COUNT_POLICY_CHUNKS(Kind.READ, "count-policy-chunks", Set.of("orgId", "documentId")),

  /**
   * DR-16: deleting one organization's nodes in batches (each returns {@code deleted}), and counting what is left.
   * Only the offboarding job runs them ({@link Neo4jGraph#deleteBatch}); every one is scoped by the orgId.
   */
  OFFBOARD_DELETE_POLICY_CHUNKS(Kind.OFFBOARD, "offboard-delete-policy-chunks", Set.of("orgId", "limit")),
  OFFBOARD_DELETE_PACKET_NODES(Kind.OFFBOARD, "offboard-delete-packet-nodes", Set.of("orgId", "limit")),
  OFFBOARD_DELETE_ORG_NODES(Kind.OFFBOARD, "offboard-delete-org-nodes", Set.of("orgId", "limit")),
  COUNT_ORG_NODES(Kind.READ, "count-org-nodes", Set.of("orgId"));

  /**
   * SCHEMA and INGEST run only from the ingest command; PACKET at packet load; POLICY from organization knowledge
   * indexing (one organization's policy chunks); OFFBOARD from the organization deletion job (DR-16); READ anywhere.
   */
  public enum Kind { SCHEMA, INGEST, PACKET, POLICY, OFFBOARD, READ }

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
