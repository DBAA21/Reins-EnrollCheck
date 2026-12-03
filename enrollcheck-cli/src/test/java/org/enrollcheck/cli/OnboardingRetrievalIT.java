package org.enrollcheck.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.enrollcheck.core.knowledge.Chunker;
import org.enrollcheck.core.knowledge.CorpusIngestor;
import org.enrollcheck.core.knowledge.MiniLmEmbedder;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.core.knowledge.Neo4jGraph;
import org.enrollcheck.core.knowledge.Neo4jKnowledgeStore;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.plugin.daycare.DaycarePlugin;
import org.enrollcheck.plugin.onboarding.OnboardingPlugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.testcontainers.neo4j.Neo4jContainer;

/**
 * The onboarding-ma corpus in Neo4j next to daycare-ma's much larger one: questions find their passages, a search
 * never crosses into the other plugin (KR-03), and the small corpus still gets k hits (the M2 known issue about
 * filtering by plugin after a global top-N).
 */
@Tag("integration")
class OnboardingRetrievalIT {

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
    ingestor.ingest(new DaycarePlugin());
    report = ingestor.ingest(new OnboardingPlugin());
    store = new Neo4jKnowledgeStore(graph, embedder, new OnboardingPlugin());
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

  private static List<String> top(String query, int k) {
    return store.search(OnboardingPlugin.ID, query, k).stream().map(ScoredPassage::passage).map(p -> p.chunkId()).toList();
  }

  @Test
  void ingestsEveryPassageAndRequirement() {
    assertThat(report.passages()).isEqualTo(26);
    assertThat(report.requirements()).isEqualTo(7);
    assertThat(store.query(NamedQuery.CITATIONS_FOR, Map.of("pluginId", OnboardingPlugin.ID, "requirementId", "OB-06")))
        .extracting(r -> r.values().get("chunkId"))
        .containsExactly("dor-new-hire-reporting#report-new-hires-within-14-days-of-the-first-day-of-work");
  }

  @Test
  void findsTheSection2DeadlineForAnEmployerQuestion() {
    assertThat(top("how many business days does the employer have to complete Section 2 of Form I-9", 5))
        .contains("uscis-i9-instructions#form-i-9-instructions-section-2-within-three-business-days-after-the-first-day");
  }

  @Test
  void findsThePfmlNoticeForANewEmployeeQuestion() {
    assertThat(top("when must a new employee be told about paid family and medical leave", 5))
        .contains("dfml-pfml-notice#pfml-notice-new-employees-within-30-days-of-hire");
  }

  @Test
  void neverReturnsAnotherPluginsPassagesAndStillGetsKHits() {
    var hits = top("signed record kept on file for each person", 8);
    assertThat(hits).hasSize(8).allSatisfy(id -> assertThat(id).doesNotStartWith("eec-").doesNotStartWith("occs-"));
  }
}
