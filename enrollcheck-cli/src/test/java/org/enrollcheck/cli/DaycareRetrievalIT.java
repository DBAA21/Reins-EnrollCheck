package org.enrollcheck.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.enrollcheck.core.knowledge.Chunker;
import org.enrollcheck.core.knowledge.CorpusIngestor;
import org.enrollcheck.core.knowledge.MiniLmEmbedder;
import org.enrollcheck.core.knowledge.Neo4jGraph;
import org.enrollcheck.core.knowledge.Neo4jKnowledgeStore;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.plugin.daycare.DaycarePlugin;
import org.enrollcheck.plugin.stub.LibraryCardPlugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.testcontainers.neo4j.Neo4jContainer;

/**
 * The real daycare-ma corpus (seven EEC regulations) in Neo4j: semantic search finds the sections the
 * requirements rest on, among the distractor regulations, and never crosses into another plugin. It
 * lives in the CLI module because it needs the core's Neo4j store and both plugins (PX-01, PX-02).
 */
@Tag("integration")
class DaycareRetrievalIT {

  static Neo4jContainer neo4j;
  static Driver driver;
  static Neo4jKnowledgeStore store;
  static CorpusIngestor.Report report;

  @BeforeAll
  static void ingest() {
    neo4j = new Neo4jContainer("neo4j:5.26.32-community").withoutAuthentication();
    neo4j.start();
    driver = GraphDatabase.driver(neo4j.getBoltUrl(), AuthTokens.none());
    var graph = new Neo4jGraph(driver);
    var embedder = new MiniLmEmbedder();
    var ingestor = new CorpusIngestor(graph, embedder, new Chunker());
    report = ingestor.ingest(new DaycarePlugin());
    ingestor.ingest(new LibraryCardPlugin());
    store = new Neo4jKnowledgeStore(graph, embedder, new DaycarePlugin());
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

  private static java.util.List<String> top(String query, int k) {
    return store.search(DaycarePlugin.ID, query, k).stream().map(ScoredPassage::passage).map(p -> p.chunkId()).toList();
  }

  @Test
  void ingestsEveryPassageAndRequirement() {
    assertThat(report.passages()).isEqualTo(494);
    assertThat(report.chunks()).isGreaterThanOrEqualTo(494);
    assertThat(report.requirements()).isEqualTo(5);
    assertThat(store.query(NamedQuery.CITATIONS_FOR, Map.of("pluginId", DaycarePlugin.ID, "requirementId", "DC-01")))
        .extracting(r -> r.values().get("chunkId"))
        .containsExactly("eec-606-cmr-7#606-cmr-7-04-7-children-s-records",
            "eec-606-cmr-7#606-cmr-7-04-8-children-s-record-exceptions");
  }

  @Test
  void findsTheChildrensRecordsSectionForAnExamQuestion() {
    assertThat(top("how recent must a child's physical examination be at admission", 5))
        .contains("eec-606-cmr-7#606-cmr-7-04-7-children-s-records");
  }

  @Test
  void findsTheRecordExceptionsForAReligiousExemption() {
    assertThat(top("parent objects to immunization because of sincere religious beliefs", 5))
        .contains("eec-606-cmr-7#606-cmr-7-04-8-children-s-record-exceptions");
  }

  @Test
  void neverReturnsAnotherPluginsPassages() {
    assertThat(top("proof of a local address for a library card", 10))
        .isNotEmpty().allSatisfy(id -> assertThat(id).doesNotStartWith("library-card-policy#"));
  }
}
