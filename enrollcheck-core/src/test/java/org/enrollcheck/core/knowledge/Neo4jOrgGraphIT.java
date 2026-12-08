package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.testcontainers.neo4j.Neo4jContainer;

/**
 * DR-16 on a real Neo4j: deleting one organization's nodes in batches removes its packet nodes, policy chunks
 * (orphans too) and any other node with its orgId, and leaves the other organization and the shared regulations.
 */
@Tag("integration")
class Neo4jOrgGraphIT {

  static Neo4jContainer neo4j;
  static Driver driver;
  static Neo4jGraph graph;
  static final OrgId A = OrgId.random();
  static final OrgId B = OrgId.random();

  @BeforeAll
  static void start() {
    neo4j = new Neo4jContainer(Neo4jKnowledgeStoreIT.IMAGE).withoutAuthentication();
    neo4j.start();
    driver = GraphDatabase.driver(neo4j.getBoltUrl(), AuthTokens.none());
    graph = new Neo4jGraph(driver);
    new CorpusIngestor(graph, new MiniLmEmbedder(), new Chunker()).ingest(new FakePlugin());
  }

  @AfterAll
  static void stop() {
    if (driver != null) {
      driver.close();
    }
    if (neo4j != null) {
      neo4j.stop();
    }
  }

  /** Test-only seeding straight through the driver: packets, a policy chunk, an orphan chunk, an odd node. */
  static void seed(OrgId org, int packets) {
    try (var s = driver.session()) {
      s.run("""
          UNWIND range(1, $n) AS i
          CREATE (p:Packet {key: $org + '|p|' + i, orgId: $org})-[:FOR]->(:Applicant {orgId: $org})
          CREATE (p)-[:CONTAINS]->(:Document {orgId: $org})
          WITH p
          MATCH (r:Requirement) WITH p, r LIMIT 1
          CREATE (p)-[:SUBJECT_TO]->(r)
          """, Map.of("org", org.toString(), "n", packets)).consume();
      s.run("CREATE (:PolicyChunk {key: $org + '|c1', orgId: $org, documentId: 'd1'})", Map.of("org", org.toString()))
          .consume();
      s.run("CREATE (:PolicyChunk {key: $org + '|orphan', orgId: $org})", Map.of("org", org.toString())).consume();
      s.run("CREATE (:SomethingElse {orgId: $org})", Map.of("org", org.toString())).consume();
    }
  }

  static Map<String, Object> shared() {
    try (var s = driver.session()) {
      return s.run("MATCH (n) WHERE n.orgId IS NULL RETURN count(n) AS nodes, "
          + "COUNT { MATCH (:Requirement)-[r]->() RETURN r } AS outgoing").single().asMap();
    }
  }

  @Test
  void deletesOneOrganizationsNodesInBatchesAndNothingElse() {
    seed(A, 7);
    seed(B, 2);
    var org = new Neo4jOrgGraph(graph);
    long bBefore = org.remaining(B);
    Map<String, Object> sharedBefore = shared();
    assertThat(org.remaining(A)).isEqualTo(7 * 3 + 3);

    long total = 0;
    int calls = 0;
    for (long n = org.deleteBatch(A, 5); n > 0; n = org.deleteBatch(A, 5)) {
      assertThat(n).isLessThanOrEqualTo(5);
      total += n;
      calls++;
    }
    assertThat(total).isEqualTo(24);
    assertThat(calls).as("in batches").isGreaterThan(4);
    assertThat(org.remaining(A)).isZero();
    assertThat(org.remaining(B)).isEqualTo(bBefore);
    assertThat(shared()).as("shared regulation nodes and their edges").isEqualTo(sharedBefore);
    assertThat(org.deleteBatch(A, 5)).as("again: nothing").isZero();
  }

  @Test
  void theOffboardQueriesAreWritesOnly() {
    for (NamedQuery q : List.of(NamedQuery.OFFBOARD_DELETE_ORG_NODES, NamedQuery.OFFBOARD_DELETE_PACKET_NODES,
        NamedQuery.OFFBOARD_DELETE_POLICY_CHUNKS)) {
      assertThat(q.kind()).isEqualTo(NamedQuery.Kind.OFFBOARD);
      org.assertj.core.api.Assertions.assertThatThrownBy(() -> graph.write(q, Map.of("orgId", "x", "limit", 1L)))
          .hasMessageContaining("not a write query");
    }
  }
}
