package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.llm.LlmMessage;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.JudgeScripts;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.enrollcheck.core.verify.CitationCheck;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * KL-03 end to end in the core, with the fake LLM: a review sees its organization's snapshot and nothing else. Its
 * own policy passage reaches the prompts, can be cited and passes CitationCheck and the Judge; another
 * organization's policy id is refused exactly like a made-up id; a snapshot of another organization or checklist
 * fails before any LLM call.
 */
class SessionOrgKnowledgeTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  static final OrgId ORG_A = OrgId.random();
  static final OrgId ORG_B = OrgId.random();
  static final Passage OWN = new Passage("policy:doc-a#1", "Signed forms",
      "Every request form is signed by the holder before it is filed.", "Front desk rules");
  static final Passage OTHERS = new Passage("policy:doc-b#1", "Signed forms",
      "Request forms are signed by two staff members.", "Another organization's rules");
  static final OrgKnowledge KNOWLEDGE_A = OrgKnowledge.of(ORG_A, FakePlugin.ID, List.of(OWN));

  final Packet packet = TestPackets.missingIdProof();

  /** Submits one INCONSISTENT finding on FP-03 citing {@code chunkId}; the corrected turn submits nothing. */
  static FakeLlmClient citing(Packet packet, String chunkId) {
    return new FakeLlmClient().otherwise(req -> {
      if (req.purpose() == Purpose.JUDGE) {
        return JudgeScripts.verifyAll(req);
      }
      if (req.purpose() == Purpose.REVIEWER_EXTRACT) {
        return ReviewerScripts.recordAll(packet);
      }
      if (req.purpose() == Purpose.REVIEWER_REVISE) {
        return ReviewerScripts.withdrawAll(req);
      }
      return req.messages().size() == 1 ? submit(chunkId) : ReviewerScripts.submitNothing();
    });
  }

  static LlmResponse submit(String chunkId) {
    return FakeLlmClient.tools(toolUse("submit_findings", """
        {"summary":"one issue","findings":[{"type":"INCONSISTENT","requirementId":"FP-03",
          "summary":"The form is not signed the way the policy asks.","description":"Signature differs",
          "evidence":[{"documentId":"d1","page":1,"quote":"Holder: Alex Sample"}],
          "citations":["%s"]}]}""".formatted(chunkId)));
  }

  ReviewSupervisor.SubmitResult submit(FakeLlmClient llm, OrgId orgId, Packet packet, OrgKnowledge knowledge) {
    var harness = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    harness.supervisor().tell(new ReviewSupervisor.SubmitPacket(orgId, packet, ReviewConfig.FULL, probe.getRef(),
        null, knowledge));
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
  void theOwnPolicyIsRetrievedCitedCheckedAndVerified() throws Exception {
    var llm = citing(packet, OWN.chunkId());
    var report = done(submit(llm, ORG_A, packet, KNOWLEDGE_A));

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).filteredOn(f -> f.origin() == Origin.LLM).singleElement().satisfies(f -> {
      assertThat(f.citations()).extracting(c -> c.chunkId()).containsExactly(OWN.chunkId());
      assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED);
      // The code pre-check accepts it with the session's plugin, and refuses it with the shared plugin alone.
      var scoped = ScopedPlugin.of(new FakePlugin(), ORG_A, KNOWLEDGE_A);
      assertThat(CitationCheck.problems(f, packet, scoped)).isEmpty();
      assertThat(CitationCheck.problems(f, packet, new FakePlugin()))
          .contains("citation " + OWN.chunkId() + " is not in the corpus");
    });

    var propose = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).findFirst().orElseThrow();
    assertThat(propose.system()).endsWith(ReviewerPrompts.POLICY_NOTE);
    assertThat(userText(propose)).contains(ReviewerPrompts.POLICY_HEADER + "<org-policy>\n[" + OWN.chunkId() + "] ")
        .doesNotContain(OTHERS.chunkId());
    var judge = llm.requests().stream().filter(r -> r.purpose() == Purpose.JUDGE).findFirst().orElseThrow();
    assertThat(judge.system()).endsWith(JudgePrompts.POLICY_NOTE);
    assertThat(userText(judge)).contains("<org-policy>").contains(OWN.text());

    // The retrieval step logged the policy chunk with the regulation passages.
    assertThat(ReviewHarness.trajectory(report)).filteredOn(e -> e.eventType() == EventType.RETRIEVAL)
        .anySatisfy(e -> assertThat(e.payload().get("chunkIds").toString()).contains(OWN.chunkId()));
  }

  @Test
  void anotherOrganizationsPolicyIdIsRefusedLikeAMadeUpOne() {
    var others = citing(packet, OTHERS.chunkId());
    var report = done(submit(others, ORG_A, packet, KNOWLEDGE_A));
    var madeUp = citing(packet, "policy:doc-zz#1");
    done(submit(madeUp, ORG_A, packet, KNOWLEDGE_A));

    assertThat(report.findings()).noneMatch(f -> f.citations().stream().anyMatch(c -> c.chunkId().equals(OTHERS.chunkId())));
    String refusal = correction(others).replace(OTHERS.chunkId(), "<id>");
    assertThat(refusal).contains("<id> is not a chunkId of this corpus");
    assertThat(refusal).as("no existence oracle").isEqualTo(correction(madeUp).replace("policy:doc-zz#1", "<id>"));
    // Org B's text never reaches org A's prompts.
    assertThat(others.requests()).allSatisfy(r -> assertThat(r.messages().toString()).doesNotContain(OTHERS.text()));
  }

  private static String correction(FakeLlmClient llm) {
    return llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE && r.messages().size() > 1)
        .findFirst().map(ReviewerScripts::toolResultsText).orElseThrow();
  }

  @Test
  void aSnapshotOfAnotherOrganizationFailsBeforeAnyLlmCall() {
    var llm = citing(packet, OWN.chunkId());
    var result = submit(llm, ORG_B, packet, KNOWLEDGE_A);
    assertThat(result).isInstanceOf(ReviewSupervisor.Rejected.class);
    assertThat(llm.callCount()).isZero();
  }

  @Test
  void aSnapshotOfAnotherChecklistFailsBeforeAnyLlmCall() {
    var llm = citing(packet, OWN.chunkId());
    var result = submit(llm, ORG_A, packet, OrgKnowledge.of(ORG_A, "another-plugin", List.of(OWN)));
    assertThat(result).isInstanceOf(ReviewSupervisor.Rejected.class);
    assertThat(llm.callCount()).isZero();
  }

  @Test
  void withoutTheSnapshotThePolicyIdIsRefused() {
    var llm = citing(packet, OWN.chunkId());
    var report = done(submit(llm, ORG_A, packet, OrgKnowledge.NONE));
    assertThat(report.findings()).noneMatch(f -> f.citations().stream().anyMatch(c -> c.chunkId().equals(OWN.chunkId())));
    assertThat(llm.requests()).allSatisfy(r -> assertThat(r.system()).doesNotContain(ReviewerPrompts.POLICY_NOTE));
  }
}
