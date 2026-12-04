package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.testcontainers.neo4j.Neo4jContainer;

/**
 * The Neo4j knowledge layer against a real Neo4j 5 (Testcontainers; needs Docker, no secrets).
 * Two neutral test plugins share one database, as daycare-ma and onboarding-ma will.
 */
@Tag("integration")
class Neo4jKnowledgeStoreIT {

  /** Same image as docker-compose.yml (enrollcheck-bom property neo4j.image). */
  static final String IMAGE = "neo4j:5.26.32-community";

  static Neo4jContainer neo4j;
  static Driver driver;
  static Neo4jGraph graph;
  static final Embedder EMBEDDER = new MiniLmEmbedder();
  static final FakePlugin PERMIT = new FakePlugin();
  static final ChecksPlugin CHECKS = new ChecksPlugin();

  @BeforeAll
  static void start() {
    neo4j = new Neo4jContainer(IMAGE).withoutAuthentication();
    neo4j.start();
    driver = GraphDatabase.driver(neo4j.getBoltUrl(), AuthTokens.none());
    graph = new Neo4jGraph(driver);
    new CorpusIngestor(graph, EMBEDDER, new Chunker()).ingest(PERMIT);
    // Tiny windows so this corpus exercises split passages.
    new CorpusIngestor(graph, EMBEDDER, new Chunker(5, 1)).ingest(CHECKS);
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

  private static Neo4jKnowledgeStore store(org.enrollcheck.api.EnrollCheckPlugin p) {
    return new Neo4jKnowledgeStore(graph, EMBEDDER, p);
  }

  private static List<String> counts(String pluginId) {
    return graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", pluginId)).stream()
        .map(r -> r.values().toString()).toList();
  }

  @Test
  void kr01ReingestingGivesTheSameChunkIdsAndCounts() {
    var before = counts(FakePlugin.ID);
    var idsBefore = graph.read(NamedQuery.LIST_CHUNK_IDS, Map.of("pluginId", ChecksPlugin.ID));
    var report = new CorpusIngestor(graph, EMBEDDER, new Chunker()).ingest(PERMIT);
    new CorpusIngestor(graph, EMBEDDER, new Chunker(5, 1)).ingest(CHECKS);
    assertThat(counts(FakePlugin.ID)).isEqualTo(before);
    // The split corpus too: the same chunkIds, not only the same number of them.
    assertThat(graph.read(NamedQuery.LIST_CHUNK_IDS, Map.of("pluginId", ChecksPlugin.ID))).isNotEmpty()
        .isEqualTo(idsBefore)
        .extracting(r -> r.values().get("chunkId"))
        .containsExactlyElementsOf(new Chunker(5, 1).chunk(CHECKS.corpus()).stream().map(Chunk::chunkId).sorted()
            .toList());
    assertThat(report.passages()).isEqualTo(3);
    assertThat(report.chunks()).isEqualTo(3);
    assertThat(graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", FakePlugin.ID)).get(0).values())
        .containsEntry("chunks", 3L).containsEntry("passages", 3L);
  }

  @Test
  void kr02TopKSearchReturnsChunkIdsWithScores() {
    var hits = store(PERMIT).search(FakePlugin.ID, "a visitor needs a guest pass", 2);
    assertThat(hits).hasSize(2);
    assertThat(hits.get(0).passage().chunkId()).isEqualTo("permit-rules#section-2-visitors");
    assertThat(hits).allSatisfy(h -> assertThat(h.score()).isBetween(0.0, 1.0));
    assertThat(hits.get(0).score()).isGreaterThanOrEqualTo(hits.get(1).score());
  }

  @Test
  void kr02SplitPassagesComeBackAsOnePassageWithItsFullText() {
    var report = graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", ChecksPlugin.ID)).get(0).values();
    assertThat((Long) report.get("chunks")).isGreaterThan((Long) report.get("passages"));
    var hits = store(CHECKS).search(ChecksPlugin.ID, "valid for twelve months from its issue date", 3);
    assertThat(hits).extracting(h -> h.passage().chunkId()).doesNotHaveDuplicates()
        .allSatisfy(id -> assertThat(id).doesNotContain("~"));
    assertThat(hits.get(0).passage().text())
        .isEqualTo("A request form is valid for twelve months from its issue date.");
  }

  @Test
  void kr03OnePluginNeverSeesAnothersRegulations() {
    var hits = store(CHECKS).search(ChecksPlugin.ID, "proof of identity before a permit is issued", 5);
    assertThat(hits).isNotEmpty().allSatisfy(h -> assertThat(h.passage().chunkId()).startsWith("check-rules#"));
    assertThat(store(CHECKS).search(FakePlugin.ID, "identity", 5)).isEmpty();
  }

  @Test
  void kr04AHitComesWithItsNextNeighbors() {
    assertThat(store(PERMIT).neighbors(FakePlugin.ID, "permit-rules#section-2-visitors"))
        .extracting(h -> h.passage().chunkId())
        .containsExactly("permit-rules#section-1-identity", "permit-rules#section-3-requests");
  }

  @Test
  void kr06MissingDocumentsWorksOnALoadedPacketAndMatchesTheInMemoryStore() {
    var packet = TestPackets.missingIdProof();
    Set<String> applicable = Set.of("FP-01", "FP-03");
    var neo = store(PERMIT);
    var mem = new InMemoryKnowledgeStore(PERMIT);
    neo.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, packet, applicable);
    mem.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, packet, applicable);
    for (NamedQuery q : List.of(NamedQuery.MISSING_DOCUMENTS, NamedQuery.REQUIREMENTS_FOR)) {
      Map<String, Object> params = Map.of("orgId", org.enrollcheck.core.store.OrgId.DEVELOPER.toString(), "pluginId", FakePlugin.ID, "packetId", packet.packetId());
      assertThat(neo.query(q, params)).as(q.name()).isEqualTo(mem.query(q, params));
    }
    var missing = neo.query(NamedQuery.MISSING_DOCUMENTS, Map.of("orgId", org.enrollcheck.core.store.OrgId.DEVELOPER.toString(), "pluginId", FakePlugin.ID, "packetId", "p-missing"));
    assertThat(missing).singleElement().satisfies(r -> assertThat(r.values()).containsEntry("requirement", "FP-01"));
    Map<String, Object> cite = Map.of("pluginId", FakePlugin.ID, "requirementId", "FP-03");
    assertThat(neo.query(NamedQuery.CITATIONS_FOR, cite)).isEqualTo(mem.query(NamedQuery.CITATIONS_FOR, cite));
    assertThat(neo.passagesFor(FakePlugin.ID, applicable)).extracting(h -> h.passage().chunkId())
        .containsExactlyInAnyOrderElementsOf(mem.passagesFor(FakePlugin.ID, applicable).stream()
            .map(h -> h.passage().chunkId()).toList());
  }

  @Test
  void kr06ReloadingAPacketReplacesItsDocuments() {
    var neo = store(PERMIT);
    neo.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, TestPackets.missingIdProof(), Set.of("FP-01"));
    var complete = TestPackets.packet("p-missing").document("d1", "request_form", "x").document("d2", "id_proof", "y")
        .build();
    neo.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, complete, Set.of("FP-01"));
    assertThat(neo.query(NamedQuery.MISSING_DOCUMENTS, Map.of("orgId", org.enrollcheck.core.store.OrgId.DEVELOPER.toString(), "pluginId", FakePlugin.ID, "packetId", "p-missing")))
        .isEmpty();
  }

  @Test
  void kr05AWholeGroundedReviewOnNeo4jLeavesRegulationNodesUnchanged(@org.junit.jupiter.api.io.TempDir java.nio.file.Path out)
      throws Exception {
    var before = graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", FakePlugin.ID));
    var packet = TestPackets.missingIdProof();
    var turns = new java.util.concurrent.atomic.AtomicInteger();
    var llm = new org.enrollcheck.core.testkit.FakeLlmClient().otherwise(req -> {
      if (req.purpose() == org.enrollcheck.core.llm.Purpose.REVIEWER_EXTRACT) {
        return org.enrollcheck.core.testkit.ReviewerScripts.recordAll(packet);
      }
      return switch (turns.getAndIncrement()) {
        case 0 -> org.enrollcheck.core.testkit.FakeLlmClient.tools(
            org.enrollcheck.core.testkit.FakeLlmClient.toolUse("missing_documents", "{}"));
        case 1 -> org.enrollcheck.core.testkit.ReviewerScripts.search("proof of identity");
        default -> org.enrollcheck.core.testkit.ReviewerScripts.submitNothing();
      };
    });
    var testKit = akka.actor.testkit.typed.javadsl.ActorTestKit.create();
    try {
      var harness = new org.enrollcheck.core.testkit.ReviewHarness(testKit, PERMIT, llm,
          org.enrollcheck.core.testkit.ScriptedApprover.approving(), org.enrollcheck.core.testkit.TestSettings.create(out),
          p -> new Neo4jKnowledgeStore(graph, EMBEDDER, p));
      var report = harness.review(packet, org.enrollcheck.core.model.ReviewConfig.GROUNDED);
      assertThat(report.status()).isEqualTo(org.enrollcheck.core.model.SessionStatus.COMPLETED);
      var turn1 = llm.requests().stream().filter(r -> r.purpose() == org.enrollcheck.core.llm.Purpose.REVIEWER_PROPOSE)
          .toList().get(1);
      assertThat(org.enrollcheck.core.testkit.ReviewerScripts.toolResultsText(turn1))
          .contains("\"requirement\":\"FP-01\"").contains("Section 1 Identity");
      var turn2 = llm.requests().stream().filter(r -> r.purpose() == org.enrollcheck.core.llm.Purpose.REVIEWER_PROPOSE)
          .toList().get(2);
      assertThat(org.enrollcheck.core.testkit.ReviewerScripts.toolResultsText(turn2))
          .contains("permit-rules#section-1-identity");
    } finally {
      testKit.shutdownTestKit();
    }
    assertThat(graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", FakePlugin.ID))).isEqualTo(before);
  }

  @Test
  void kr05AReviewsReadsAndPacketLoadsLeaveRegulationNodesUnchanged() {
    var before = graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", FakePlugin.ID));
    var neo = store(PERMIT);
    neo.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, TestPackets.complete(), Set.of("FP-01", "FP-03"));
    neo.search(FakePlugin.ID, "signed request form", 3);
    neo.passagesFor(FakePlugin.ID, Set.of("FP-03"));
    neo.query(NamedQuery.MISSING_DOCUMENTS, Map.of("orgId", org.enrollcheck.core.store.OrgId.DEVELOPER.toString(), "pluginId", FakePlugin.ID, "packetId", "p-complete"));
    assertThat(graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", FakePlugin.ID))).isEqualTo(before);
  }

  /** TI-04: a packet loaded for one organization is invisible to another's queries, even with the same packet id. */
  @Test
  void packetQueriesAreOrgScoped() {
    var neo = store(PERMIT);
    var a = org.enrollcheck.core.store.OrgId.random();
    var b = org.enrollcheck.core.store.OrgId.random();
    var packet = TestPackets.missingIdProof();
    neo.loadPacket(a, packet, Set.of("FP-01", "FP-03"));
    for (NamedQuery q : List.of(NamedQuery.MISSING_DOCUMENTS, NamedQuery.REQUIREMENTS_FOR)) {
      assertThat(neo.query(q, Map.of("orgId", a.toString(), "pluginId", FakePlugin.ID, "packetId", packet.packetId())))
          .as(q + " for its own organization").isNotEmpty();
      assertThat(neo.query(q, Map.of("orgId", b.toString(), "pluginId", FakePlugin.ID, "packetId", packet.packetId())))
          .as(q + " for another organization").isEmpty();
    }
    // The same packet id in org B is its own packet: loading it leaves A's untouched.
    var complete = TestPackets.packet(packet.packetId()).document("d1", "request_form", "x")
        .document("d2", "id_proof", "y").build();
    neo.loadPacket(b, complete, Set.of("FP-01"));
    assertThat(neo.query(NamedQuery.MISSING_DOCUMENTS,
        Map.of("orgId", a.toString(), "pluginId", FakePlugin.ID, "packetId", packet.packetId()))).isNotEmpty();
    assertThat(neo.query(NamedQuery.MISSING_DOCUMENTS,
        Map.of("orgId", b.toString(), "pluginId", FakePlugin.ID, "packetId", packet.packetId()))).isEmpty();
  }
}
