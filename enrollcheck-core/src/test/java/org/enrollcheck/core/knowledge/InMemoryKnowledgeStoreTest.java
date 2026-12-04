package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.Test;

/** The in-memory store answers the tool queries the same way the Neo4j store does (see Neo4jKnowledgeStoreIT). */
class InMemoryKnowledgeStoreTest {

  private final InMemoryKnowledgeStore store = new InMemoryKnowledgeStore(new FakePlugin());

  @Test
  void missingDocumentsListsUnmetRequirementsWithCitations() {
    store.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, TestPackets.missingIdProof(), Set.of("FP-01", "FP-03"));
    var rows = store.query(NamedQuery.MISSING_DOCUMENTS, Map.of("orgId", org.enrollcheck.core.store.OrgId.DEVELOPER.toString(), "pluginId", FakePlugin.ID, "packetId", "p-missing"));
    assertThat(rows).singleElement().satisfies(r -> assertThat(r.values()).isEqualTo(Map.of(
        "requirement", "FP-01", "documentTypes", java.util.List.of("Proof of identity"),
        "citations", java.util.List.of("Section 1 Identity"))));
  }

  @Test
  void requirementsForListsOnlyApplicableOnes() {
    store.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, TestPackets.complete(), Set.of("FP-01", "FP-03"));
    var rows = store.query(NamedQuery.REQUIREMENTS_FOR, Map.of("orgId", org.enrollcheck.core.store.OrgId.DEVELOPER.toString(), "pluginId", FakePlugin.ID, "packetId", "p-complete"));
    assertThat(rows).extracting(r -> r.values().get("requirement")).containsExactly("FP-01", "FP-03");
    assertThat(rows.get(1).values()).containsEntry("rules", java.util.List.of("FP-03:presence", "FP-03:signature"));
  }

  @Test
  void citationsForReturnsThePassageText() {
    var rows = store.query(NamedQuery.CITATIONS_FOR, Map.of("pluginId", FakePlugin.ID, "requirementId", "FP-02"));
    assertThat(rows).singleElement().satisfies(r -> assertThat(r.values())
        .containsEntry("chunkId", "permit-rules#section-2-visitors")
        .containsEntry("text", "A visitor must also hold a guest pass."));
  }

  @Test
  void anotherPluginSeesNothing() {
    store.loadPacket(org.enrollcheck.core.store.OrgId.DEVELOPER, TestPackets.missingIdProof(), Set.of("FP-01"));
    assertThat(store.query(NamedQuery.MISSING_DOCUMENTS, Map.of("orgId", org.enrollcheck.core.store.OrgId.DEVELOPER.toString(), "pluginId", "other", "packetId", "p-missing")))
        .isEmpty();
    assertThat(store.search("other", "identity", 3)).isEmpty();
  }

  @Test
  void neighborsAreThePassagesBeforeAndAfter() {
    assertThat(store.neighbors(FakePlugin.ID, "permit-rules#section-2-visitors"))
        .extracting(sp -> sp.passage().chunkId())
        .containsExactly("permit-rules#section-1-identity", "permit-rules#section-3-requests");
  }

  /** TI-04 in the in-memory store, as in the graph. */
  @Test
  void packetQueriesAreOrgScoped() {
    var store = new InMemoryKnowledgeStore(new FakePlugin());
    var a = org.enrollcheck.core.store.OrgId.random();
    store.loadPacket(a, TestPackets.missingIdProof(), Set.of("FP-01", "FP-03"));
    assertThat(store.query(NamedQuery.MISSING_DOCUMENTS,
        Map.of("orgId", a.toString(), "pluginId", FakePlugin.ID, "packetId", "p-missing"))).isNotEmpty();
    assertThat(store.query(NamedQuery.MISSING_DOCUMENTS, Map.of("orgId",
        org.enrollcheck.core.store.OrgId.random().toString(), "pluginId", FakePlugin.ID, "packetId", "p-missing")))
        .isEmpty();
  }
}
