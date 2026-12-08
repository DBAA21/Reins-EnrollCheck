package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.core.knowledge.Chunker;
import org.enrollcheck.core.knowledge.CorpusIngestor;
import org.enrollcheck.core.knowledge.Embedder;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.MiniLmEmbedder;
import org.enrollcheck.core.knowledge.Neo4jGraph;
import org.enrollcheck.core.knowledge.Neo4jKnowledgeStore;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.testcontainers.neo4j.Neo4jContainer;

/**
 * Owner decision 10 (review H1) on a real Neo4j: with an organization's requirement changes, the graph tools answer
 * exactly what the in-memory backend answers, through the same decorator. The graph itself is never written to.
 */
@Tag("integration")
class OrgRequirementGraphToolsIT {

  /** Same image as Neo4jKnowledgeStoreIT and docker-compose.yml. */
  static final String IMAGE = "neo4j:5.26.32-community";

  static Neo4jContainer neo4j;
  static Driver driver;
  static Neo4jGraph graph;
  static final Embedder EMBEDDER = new MiniLmEmbedder();

  @BeforeAll
  static void start() {
    neo4j = new Neo4jContainer(IMAGE).withoutAuthentication();
    neo4j.start();
    driver = GraphDatabase.driver(neo4j.getBoltUrl(), AuthTokens.none());
    graph = new Neo4jGraph(driver);
    new CorpusIngestor(graph, EMBEDDER, new Chunker()).ingest(new ChecksPlugin());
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

  @Test
  void neo4jAndMemoryShowTheSameRows() {
    var session = OrgRequirementGraphFixture.session();
    var onNeo4j = OrgRequirementGraphFixture.answers(new Neo4jKnowledgeStore(graph, EMBEDDER, session));
    var inMemory = OrgRequirementGraphFixture.answers(new InMemoryKnowledgeStore(session));
    assertThat(onNeo4j).isEqualTo(inMemory);
    assertThat(onNeo4j.get("missing").toString()).contains("ORG-1");
  }
}
