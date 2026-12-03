package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.api.CandidateFinding;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.ReviewRule;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * SPEC v0.2 FR-11: the standard checks and plugin rules are a Reviewer tool, check_requirement. What the model
 * checks is logged as {@code invokedBy: reviewer}; every requirement it skips is checked by the session
 * ({@code invokedBy: session}), so coverage never depends on the model.
 */
class RulesAsToolsTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  /** One model turn that calls check_requirement for each id. */
  private static org.enrollcheck.core.llm.LlmResponse check(String... requirementIds) {
    var uses = new org.enrollcheck.core.llm.ContentBlock.ToolUse[requirementIds.length];
    for (int i = 0; i < requirementIds.length; i++) {
      uses[i] = toolUse("check_requirement", "{\"requirementId\":\"" + requirementIds[i] + "\"}");
    }
    return FakeLlmClient.tools(uses);
  }

  private static List<Map<String, Object>> ruleResults(List<TrajectoryEvent> events) {
    return events.stream().filter(e -> e.eventType() == EventType.RULE_RESULT).map(TrajectoryEvent::payload).toList();
  }

  @Test
  void theReviewerRunsTheChecksAsAToolAndTheSessionChecksWhatItSkipped() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenRespond(check("FP-01", "FP-01"))   // the second call returns the first result
        .thenRespond(ReviewerScripts.submitNothing());

    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out)).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).singleElement().satisfies(f -> {
      assertThat(f.origin()).isEqualTo(Origin.RULE);
      assertThat(f.requirementId()).isEqualTo("FP-01");
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
    });

    var results = ruleResults(ReviewHarness.trajectory(report));
    assertThat(results).filteredOn(r -> r.get("requirementId").equals("FP-01"))
        .singleElement().satisfies(r -> assertThat(r.get("invokedBy")).isEqualTo("reviewer"));
    assertThat(results).filteredOn(r -> !r.get("requirementId").equals("FP-01"))
        .isNotEmpty().allSatisfy(r -> assertThat(r.get("invokedBy")).isEqualTo("session"));

    // The model sees each check's outcome and findings, with their plain summary.
    var after = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).toList().get(1);
    assertThat(ReviewerScripts.toolResultsText(after)).contains("\"outcome\":\"FAIL\"")
        .contains("Proof of identity is missing.");
  }

  @Test
  void aModelThatChecksNothingStillGetsEveryRuleFinding() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenRespond(ReviewerScripts.submitNothing());

    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out)).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.findings()).extracting(f -> f.requirementId() + ":" + f.type()).containsExactly("FP-01:MISSING");
    assertThat(ruleResults(ReviewHarness.trajectory(report)))
        .isNotEmpty().allSatisfy(r -> assertThat(r.get("invokedBy")).isEqualTo("session"));
  }

  /** The tool offers only the applicable requirements (FR-05). */
  @Test
  void theToolOffersOnlyApplicableRequirements() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient().thenRespond(ReviewerScripts.recordAll(packet)).thenRespond(ReviewerScripts.submitNothing());
    new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out))
        .review(packet, ReviewConfig.GROUNDED);
    var propose = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).findFirst().orElseThrow();
    var tool = propose.tools().stream().filter(t -> t.name().equals("check_requirement")).findFirst().orElseThrow();
    var ids = new java.util.ArrayList<String>();
    tool.inputSchema().at("/properties/requirementId/enum").forEach(n -> ids.add(n.asText()));
    assertThat(ids).doesNotContain("FP-02").contains("FP-01", "FP-03");
  }

  /** FR-23: a rule that throws in the tool gives the model an error; the session then fails with the rule's error. */
  @Test
  void aRuleThatThrowsInTheToolFailsTheSessionWithTheRulesError() throws Exception {
    ReviewRule broken = new ReviewRule() {
      public String ruleId() {
        return "broken";
      }

      public String requirementId() {
        return "FP-03";
      }

      public List<CandidateFinding> evaluate(PacketFacts facts) {
        throw new IllegalStateException("bug in rule");
      }
    };
    var packet = TestPackets.complete();
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenRespond(check("FP-03"))
        .thenRespond(ReviewerScripts.submitNothing());

    var report = new ReviewHarness(testKit, new FakePlugin(List.of(broken), Set.of(FakePlugin.REMINDER)), llm,
        ScriptedApprover.approving(), TestSettings.create(out)).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("rules:").contains("bug in rule");
    var after = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).toList().get(1);
    assertThat(ReviewerScripts.toolResultsText(after)).contains("the checks of FP-03 could not run");
  }

  /** Config 3: a rule finding the Reviewer got from its tool goes through the Judge; rejected, it is UNVERIFIED. */
  @Test
  void inTheFullConfigARejectedToolFindingGoesToTheHumanWithoutRevision() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient().otherwise(req -> switch (req.purpose()) {
      case REVIEWER_EXTRACT -> ReviewerScripts.recordAll(packet);
      case REVIEWER_PROPOSE -> ReviewerScripts.toolResultsText(req).isEmpty() ? check("FP-01", "FP-03")
          : ReviewerScripts.submitNothing();
      case JUDGE -> org.enrollcheck.core.testkit.JudgeScripts.answer(req, id -> "REJECTED");
      default -> ReviewerScripts.submitNothing();
    });

    var report = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.rejecting(),
        TestSettings.create(out)).review(packet, ReviewConfig.FULL);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).singleElement().satisfies(f -> {
      assertThat(f.origin()).isEqualTo(Origin.RULE);
      assertThat(f.status()).isEqualTo(org.enrollcheck.core.model.FindingStatus.UNVERIFIED);
    });
    assertThat(llm.requests()).noneMatch(r -> r.purpose() == Purpose.REVIEWER_REVISE);
    assertThat(ruleResults(ReviewHarness.trajectory(report))).filteredOn(r -> r.get("requirementId").equals("FP-01"))
        .singleElement().satisfies(r -> assertThat(r.get("invokedBy")).isEqualTo("reviewer"));
  }

  /** FR-23: a proposal that fails after some checks keeps their findings, and logs each check once. */
  @Test
  void aProposalThatFailsAfterSomeChecksKeepsTheirFindings() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenRespond(check("FP-01"))
        .thenFail(org.enrollcheck.core.llm.LlmCallException.Kind.INVALID_REQUEST);

    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out)).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("proposal:");
    assertThat(report.findings()).extracting(f -> f.requirementId() + ":" + f.type()).containsExactly("FP-01:MISSING");
    var results = ruleResults(ReviewHarness.trajectory(report));
    assertThat(results).filteredOn(r -> r.get("requirementId").equals("FP-01"))
        .singleElement().satisfies(r -> assertThat(r.get("invokedBy")).isEqualTo("reviewer"));
    assertThat(results).filteredOn(r -> r.get("requirementId").equals("FP-03"))
        .isNotEmpty().allSatisfy(r -> assertThat(r.get("invokedBy")).isEqualTo("session"));
  }

  /** NFR-06: check calls count as tool steps; at the cap the session ends BUDGET_EXCEEDED and keeps the findings. */
  @Test
  void checkCallsCountAgainstTheToolStepCap() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenRespond(check("FP-01", "FP-03"))
        .thenRespond(ReviewerScripts.submitNothing());

    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out, "caps.tool-steps = 3")).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.BUDGET_EXCEEDED);
    assertThat(report.findings()).extracting(f -> f.requirementId() + ":" + f.type()).containsExactly("FP-01:MISSING");
  }

  /** FR-23: one rule that throws fails the session, but every other requirement's findings are still reported. */
  @Test
  void aThrowingRuleKeepsTheOtherRequirementsFindings() throws Exception {
    ReviewRule broken = new ReviewRule() {
      public String ruleId() {
        return "broken";
      }

      public String requirementId() {
        return "FP-03";
      }

      public List<CandidateFinding> evaluate(PacketFacts facts) {
        throw new IllegalStateException("bug in rule");
      }
    };
    var packet = TestPackets.missingIdProof();  // has the request form the broken FP-03 rule runs on
    var llm = new FakeLlmClient().thenRespond(ReviewerScripts.recordAll(packet)).thenRespond(ReviewerScripts.submitNothing());

    var report = new ReviewHarness(testKit, new FakePlugin(List.of(broken), Set.of(FakePlugin.REMINDER)), llm,
        ScriptedApprover.approving(), TestSettings.create(out)).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("rules:").contains("bug in rule");
    assertThat(report.findings()).extracting(f -> f.requirementId() + ":" + f.type()).contains("FP-01:MISSING");
  }
}
