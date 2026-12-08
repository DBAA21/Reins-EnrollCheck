package org.enrollcheck.core.knowledge;

import java.util.List;
import java.util.Map;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;

/** Runs {@link NamedQuery}s, and nothing else, against Neo4j. Blocking: callers keep it off actor threads. */
public final class Neo4jGraph {

  private final Driver driver;

  public Neo4jGraph(Driver driver) {
    this.driver = driver;
  }

  public List<GraphRow> read(NamedQuery query, Map<String, Object> params) {
    require(query, NamedQuery.Kind.READ);
    query.check(params);
    try (Session s = driver.session()) {
      return s.executeRead(tx -> tx.run(query.cypher(), params).list(r -> new GraphRow(r.asMap())));
    }
  }

  /** INGEST, PACKET and POLICY queries; SCHEMA statements go through {@link #schema}. */
  public void write(NamedQuery query, Map<String, Object> params) {
    if (query.kind() != NamedQuery.Kind.INGEST && query.kind() != NamedQuery.Kind.PACKET
        && query.kind() != NamedQuery.Kind.POLICY) {
      throw new IllegalArgumentException(query + " is not a write query");
    }
    query.check(params);
    try (Session s = driver.session()) {
      s.executeWriteWithoutResult(tx -> tx.run(query.cypher(), params).consume());
    }
  }

  /**
   * DR-16: one OFFBOARD batch delete, in its own write transaction; answers how many nodes it deleted. Run it until it
   * answers 0.
   */
  public long deleteBatch(NamedQuery query, Map<String, Object> params) {
    require(query, NamedQuery.Kind.OFFBOARD);
    query.check(params);
    try (Session s = driver.session()) {
      return s.executeWrite(tx -> tx.run(query.cypher(), params).single().get("deleted").asLong());
    }
  }

  /** Schema statements (constraints, the vector index) run in their own auto-commit transaction. */
  public void schema(NamedQuery query) {
    require(query, NamedQuery.Kind.SCHEMA);
    try (Session s = driver.session()) {
      s.run(query.cypher()).consume();
    }
  }

  private static void require(NamedQuery query, NamedQuery.Kind kind) {
    if (query.kind() != kind) {
      throw new IllegalArgumentException(query + " is a " + query.kind() + " query, not " + kind);
    }
  }
}
