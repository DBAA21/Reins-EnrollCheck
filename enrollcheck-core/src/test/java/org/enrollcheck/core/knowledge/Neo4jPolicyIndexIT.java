package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.ChecksPlugin;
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
 * KL-01, KL-02, KL-03, KL-06 against a real Neo4j 5 (Testcontainers; needs Docker, no secrets): organization policy
 * chunks are searched only for their own organization, plugin and snapshot, beside the shared regulations, which
 * they never change.
 */
@Tag("integration")
class Neo4jPolicyIndexIT {

  static Neo4jContainer neo4j;
  static Driver driver;
  static Neo4jGraph graph;
  static Neo4jPolicyIndex index;
  static final Embedder EMBEDDER = new MiniLmEmbedder();
  static final FakePlugin PERMIT = new FakePlugin();
  static final PolicyChunker CHUNKER = new PolicyChunker();

  static final OrgId ORG_A = OrgId.random();
  static final OrgId ORG_B = OrgId.random();
  /** Both organizations upload a document with the same id and exactly the same text. */
  static final String SAME_TEXT = "Every visitor signs the request form at the front desk before entering.";

  static List<Map<String, Object>> regulationCounts() {
    return graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", FakePlugin.ID)).stream()
        .map(GraphRow::values).toList();
  }

  static List<Map<String, Object>> regulationsBefore;

  @BeforeAll
  static void start() {
    neo4j = new Neo4jContainer(Neo4jKnowledgeStoreIT.IMAGE).withoutAuthentication();
    neo4j.start();
    driver = GraphDatabase.driver(neo4j.getBoltUrl(), AuthTokens.none());
    graph = new Neo4jGraph(driver);
    new CorpusIngestor(graph, EMBEDDER, new Chunker()).ingest(PERMIT);
    regulationsBefore = regulationCounts();
    index = new Neo4jPolicyIndex(graph, EMBEDDER);
    index.ensureSchema();
    index.index(ORG_A, FakePlugin.ID, "visitors", CHUNKER.chunk("visitors", "Org A rules", SAME_TEXT));
    index.index(ORG_B, FakePlugin.ID, "visitors", CHUNKER.chunk("visitors", "Org B rules", SAME_TEXT));
    index.index(ORG_A, ChecksPlugin.ID, "other-checklist",
        CHUNKER.chunk("other-checklist", "Org A checklist two", SAME_TEXT));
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

  static KnowledgeScope scope(OrgId org, String... ids) {
    return new KnowledgeScope(org, Set.of(ids));
  }

  static Neo4jKnowledgeStore store() {
    return new Neo4jKnowledgeStore(graph, EMBEDDER, PERMIT);
  }

  @Test
  void ownOnlyNeverReturnsAnotherOrganizationsChunkWithTheSameIdAndText() {
    var hits = store().searchPolicies(scope(ORG_A, "policy:visitors#1", "policy:other-checklist#1"), FakePlugin.ID,
        "visitor signs the request form", 5);
    assertThat(hits).singleElement().satisfies(h -> {
      assertThat(h.passage().chunkId()).isEqualTo("policy:visitors#1");
      assertThat(h.passage().source()).isEqualTo("Org A rules");
      assertThat(h.passage().text()).isEqualTo(SAME_TEXT);
    });
    var forB = store().searchPolicies(scope(ORG_B, "policy:visitors#1"), FakePlugin.ID, "visitor", 1);
    assertThat(forB).singleElement().satisfies(h -> assertThat(h.passage().source()).isEqualTo("Org B rules"));
  }

  @Test
  void sharedPlusOwnRanksRegulationsAndTheOrganizationsPolicyTogether() {
    var hits = store().search(scope(ORG_A, "policy:visitors#1"), FakePlugin.ID, "visitor guest pass request form", 8);
    assertThat(hits).extracting(h -> h.passage().chunkId())
        .contains("permit-rules#section-2-visitors", "policy:visitors#1");
    assertThat(hits).filteredOn(h -> PassageScope.isPolicy(h.passage().chunkId()))
        .allSatisfy(h -> assertThat(h.passage().source()).isEqualTo("Org A rules"));
    assertThat(hits).isSortedAccordingTo((a, b) -> Double.compare(b.score(), a.score()));
  }

  @Test
  void anotherPluginsPolicyIsNotSearched() {
    assertThat(store().searchPolicies(scope(ORG_A, "policy:other-checklist#1"), FakePlugin.ID, "visitor", 5)).isEmpty();
    var checks = new Neo4jKnowledgeStore(graph, EMBEDDER, new ChecksPlugin());
    assertThat(checks.searchPolicies(scope(ORG_A, "policy:other-checklist#1"), ChecksPlugin.ID, "visitor", 5))
        .extracting(h -> h.passage().chunkId()).containsExactly("policy:other-checklist#1");
  }

  @Test
  void onlySnapshotIdsAreSearched() {
    assertThat(store().searchPolicies(scope(ORG_A, "policy:not-in-graph#1"), FakePlugin.ID, "visitor", 5)).isEmpty();
    assertThat(store().searchPolicies(KnowledgeScope.none(ORG_A), FakePlugin.ID, "visitor", 5)).isEmpty();
  }

  @Test
  void theRegulationChunksAreUnchangedByPolicyIndexing() {
    assertThat(regulationCounts()).isEqualTo(regulationsBefore);
    assertThat(graph.read(NamedQuery.LIST_CHUNK_IDS, Map.of("pluginId", FakePlugin.ID)))
        .extracting(r -> (String) r.values().get("chunkId")).noneMatch(PassageScope::isPolicy);
  }

  @Test
  void reindexingIsIdempotentAndARemovedDocumentIsNeverSearched() {
    var org = OrgId.random();
    String text = "## Parking\nStaff park behind the building.\n## Keys\nKeys are returned every evening.";
    index.index(org, FakePlugin.ID, "parking", CHUNKER.chunk("parking", "Parking rules", text));
    index.index(org, FakePlugin.ID, "parking", CHUNKER.chunk("parking", "Parking rules", text));
    assertThat(index.chunkCount(org, "parking")).isEqualTo(2);
    var s = scope(org, "policy:parking#1", "policy:parking#2");
    assertThat(store().searchPolicies(s, FakePlugin.ID, "where do staff park", 5)).isNotEmpty();

    // A shorter new version drops the stale chunk.
    index.index(org, FakePlugin.ID, "parking", CHUNKER.chunk("parking", "Parking rules", "## Parking\nPark anywhere."));
    assertThat(index.chunkCount(org, "parking")).isEqualTo(1);

    index.remove(org, "parking");
    assertThat(index.chunkCount(org, "parking")).isZero();
    assertThat(store().searchPolicies(s, FakePlugin.ID, "where do staff park", 5)).isEmpty();
    // Another organization's document with the same id is untouched.
    assertThat(index.chunkCount(ORG_A, "visitors")).isEqualTo(1);
  }

  @Test
  void aLongPassageCollapsesIntoOneHit() {
    var org = OrgId.random();
    String para = String.join(" ", java.util.Collections.nCopies(60, "badge rules apply"));
    var result = new PolicyChunker(new Chunker(20, 5), 1000, 500).chunk("badges", "Badges", para);
    assertThat(result.chunks()).hasSizeGreaterThan(1);
    index.index(org, FakePlugin.ID, "badges", result);
    assertThat(store().searchPolicies(scope(org, "policy:badges#1"), FakePlugin.ID, "badge rules", 5))
        .singleElement().satisfies(h -> {
          assertThat(h.passage().chunkId()).isEqualTo("policy:badges#1");
          assertThat(h.passage().text()).isEqualTo(para);
        });
  }
}
