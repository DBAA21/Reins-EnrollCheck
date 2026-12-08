package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.llm.LlmMessage;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.JudgeScripts;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * KL-04 end to end in the core, with the fake LLM: a requirement the organization added is checked in code, its
 * finding cites the organization's policy, passes the code pre-check and the Judge, and is logged; a requirement
 * snapshot of another organization or checklist, or one citing a passage outside the knowledge snapshot, fails
 * before any LLM call.
 */
class SessionOrgRequirementsTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  static final OrgId ORG_A = OrgId.random();
  static final OrgId ORG_B = OrgId.random();
  static final Passage OWN = new Passage("policy:doc-a#1", "Guests",
      "Every holder also keeps a guest pass on file.", "Front desk rules");
  static final OrgKnowledge KNOWLEDGE_A = OrgKnowledge.of(ORG_A, FakePlugin.ID, List.of(OWN));
  static final OrgRequirement.Added ORG_1 = new OrgRequirement.Added("override-1", "ORG-1",
      "Guest pass on file for every holder", "guest_pass", OWN.chunkId());
  static final OrgRequirements REQUIREMENTS_A = OrgRequirements.of(ORG_A, FakePlugin.ID, List.of(ORG_1));

  final Packet packet = TestPackets.missingIdProof();

  static FakeLlmClient nothingFound(Packet packet) {
    return new FakeLlmClient().otherwise(req -> switch (req.purpose()) {
      case JUDGE -> JudgeScripts.verifyAll(req);
      case REVIEWER_EXTRACT -> ReviewerScripts.recordAll(packet);
      case REVIEWER_REVISE -> ReviewerScripts.withdrawAll(req);
      default -> ReviewerScripts.submitNothing();
    });
  }

  ReviewSupervisor.SubmitResult submit(FakeLlmClient llm, OrgId orgId, OrgKnowledge knowledge,
      OrgRequirements requirements) {
    var harness = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    harness.supervisor().tell(ReviewSupervisor.SubmitPacket.of(orgId, packet, ReviewConfig.FULL, probe.getRef())
        .withKnowledge(knowledge).withRequirements(requirements));
    return probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, Duration.ofSeconds(10));
  }

  static ReviewReport done(ReviewSupervisor.SubmitResult result) {
    assertThat(result).isInstanceOf(ReviewSupervisor.ReviewDone.class);
    return ((ReviewSupervisor.ReviewDone) result).report();
  }

  static String userText(LlmRequest r) {
    return ((LlmMessage.User) r.messages().get(0)).text();
  }

  @Test
  void anAddedRequirementIsCheckedCitedVerifiedAndLogged() throws Exception {
    var llm = nothingFound(packet);
    var report = done(submit(llm, ORG_A, KNOWLEDGE_A, REQUIREMENTS_A));

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).filteredOn(f -> f.requirementId().equals("ORG-1")).singleElement().satisfies(f -> {
      assertThat(f.findingId()).isEqualTo("ORG-1:presence#1");
      assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED);
      assertThat(f.citations()).containsExactly(new Citation("ORG-1:presence", OWN.chunkId(), OWN.section()));
    });
    // The plugin's own requirement is unchanged and still cites only the regulation.
    assertThat(report.findings()).filteredOn(f -> f.requirementId().equals("FP-01")).singleElement()
        .satisfies(f -> assertThat(f.citations()).extracting(Citation::chunkId)
            .containsExactly("permit-rules#section-1-identity"));

    var propose = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).findFirst()
        .orElseThrow();
    assertThat(userText(propose)).contains("- ORG-1: Guest pass on file for every holder " + ReviewerPrompts.ORG_MARKER
        + " (document type guest_pass)");
    assertThat(userText(propose)).contains("<org-policy>\n[" + OWN.chunkId() + "] ");
    var judge = llm.requests().stream().filter(r -> r.purpose() == Purpose.JUDGE).findFirst().orElseThrow();
    assertThat(userText(judge)).contains("on ORG-1 (Guest pass on file for every holder " + ReviewerPrompts.ORG_MARKER
        + ")").contains("<org-policy>");

    var started = ReviewHarness.trajectory(report).stream()
        .filter(e -> e.eventType() == EventType.SESSION_STARTED).findFirst().orElseThrow();
    assertThat(started.payload().get("applicableRequirements").toString()).contains("ORG-1");
    assertThat(started.payload().get("orgRequirements")).isEqualTo(List.of(Map.of("overrideId", "override-1",
        "requirementId", "ORG-1", "kind", "ADD", "check", "presence", "policyChunkId", OWN.chunkId())));
  }

  /**
   * Demo polish P1/P3: an added requirement for a document the checklist already requires reports the same missing
   * document; the document request lists it once, and names no packet id or requirement id.
   */
  @Test
  void theDocumentRequestListsAMissingDocumentOnceAndNoInternalIds() throws Exception {
    var sameDocument = new OrgRequirement.Added("override-2", "ORG-1", "Second proof of identity rule", "id_proof",
        OWN.chunkId());
    var report = done(submit(nothingFound(packet), ORG_A, KNOWLEDGE_A,
        OrgRequirements.of(ORG_A, FakePlugin.ID, List.of(sameDocument))));

    assertThat(report.findings()).filteredOn(f -> f.status() == FindingStatus.VERIFIED)
        .extracting(f -> f.requirementId()).contains("FP-01", "ORG-1");
    assertThat(report.actions()).singleElement().satisfies(a -> {
      assertThat(a.findingIds()).contains("FP-01:presence#1", "ORG-1:presence#1");
      String draft = a.draft();
      assertThat(draft.split("Proof of identity is missing from the packet", -1)).hasSize(2);
      assertThat(draft).doesNotContain("FP-01").doesNotContain("ORG-1");
    });
  }

  @Test
  void withoutChangesTheSessionStartedEventHasNoOrgRequirements() throws Exception {
    var report = done(submit(nothingFound(packet), ORG_A, KNOWLEDGE_A, OrgRequirements.NONE));
    var started = ReviewHarness.trajectory(report).stream()
        .filter(e -> e.eventType() == EventType.SESSION_STARTED).findFirst().orElseThrow();
    assertThat(started.payload()).doesNotContainKey("orgRequirements");
    assertThat(report.findings()).noneMatch(f -> f.requirementId().equals("ORG-1"));
  }

  @Test
  void requirementsOfAnotherOrganizationFailBeforeAnyLlmCall() {
    var llm = nothingFound(packet);
    var result = submit(llm, ORG_B, OrgKnowledge.NONE, REQUIREMENTS_A);
    assertThat(result).isInstanceOf(ReviewSupervisor.Rejected.class);
    assertThat(((ReviewSupervisor.Rejected) result).reason()).contains("requirements");
    assertThat(llm.callCount()).isZero();
  }

  @Test
  void requirementsOfAnotherChecklistFailBeforeAnyLlmCall() {
    var llm = nothingFound(packet);
    var result = submit(llm, ORG_A, KNOWLEDGE_A, OrgRequirements.of(ORG_A, "another-plugin", List.of(ORG_1)));
    assertThat(result).isInstanceOf(ReviewSupervisor.Rejected.class);
    assertThat(llm.callCount()).isZero();
  }

  @Test
  void aCitedPassageMissingFromTheKnowledgeSnapshotFailsClosed() {
    var llm = nothingFound(packet);
    var result = submit(llm, ORG_A, OrgKnowledge.NONE, REQUIREMENTS_A);
    assertThat(result).isInstanceOf(ReviewSupervisor.Rejected.class);
    assertThat(((ReviewSupervisor.Rejected) result).reason()).contains(OWN.chunkId());
    assertThat(llm.callCount()).isZero();
  }
}
