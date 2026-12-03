package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.typed.javadsl.Behaviors;
import akka.pattern.StatusReply;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.report.ReportWriter;
import org.enrollcheck.api.CandidateFinding;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.ReviewRule;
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

/** Session behaviour at the edges: broken rules, non-applicable requirements, Judge rejections, clocks. */
class SessionEdgeCasesTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  /** FR-23: a plugin rule that throws still gives a FAILED partial report, written to disk. */
  @Test
  void throwingRuleGivesAFailedReport() throws Exception {
    ReviewRule broken = new ReviewRule() {
      public String ruleId() { return "broken"; }
      public String requirementId() { return "FP-03"; }
      public List<CandidateFinding> evaluate(PacketFacts facts) { throw new IllegalStateException("bug in rule"); }
    };
    var packet = TestPackets.complete();
    var harness = new ReviewHarness(testKit, new FakePlugin(List.of(broken), Set.of(FakePlugin.REMINDER)),
        // FR-11 (v0.2): the propose step comes before the checks the Reviewer skipped, so it needs an answer.
        new FakeLlmClient().thenRespond(ReviewerScripts.recordAll(packet)).thenRespond(ReviewerScripts.submitNothing()),
        ScriptedApprover.approving(),
        TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("rules:").contains("bug in rule");
    assertThat(ReportWriter.reportPath(out, report.sessionId())).exists();
    assertThat(ReviewHarness.eventTypes(report)).contains(EventType.ERROR).endsWith(EventType.SESSION_COMPLETED);
  }

  /** FR-05: the Reviewer can't report on a requirement whose appliesWhen is false. */
  @Test
  void reviewerCannotReportOnNonApplicableRequirements() throws Exception {
    var packet = TestPackets.packet("p-no-visitor").attribute("visitor", "no")
        .document("d1", "request_form", "Holder: Alex Sample").document("d2", "id_proof", "Name: Alex Sample")
        .build();
    String fp02 = """
        {"summary":"s","findings":[{"type":"INCONSISTENT","requirementId":"FP-02","summary":"The documents disagree.","description":"d",
          "evidence":[{"documentId":"d1","page":1,"quote":"Holder: Alex Sample"}],
          "citations":["permit-rules#section-2-visitors"]}]}""";
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", fp02)))
        .thenRespond(ReviewerScripts.submitNothing());
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).noneMatch(f -> f.requirementId().equals("FP-02"));
    var proposeRequest = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).findFirst().orElseThrow();
    var submitTool = proposeRequest.tools().stream().filter(t -> t.name().equals("submit_findings")).findFirst().orElseThrow();
    assertThat(submitTool.inputSchema().at("/properties/findings/items/properties/requirementId/enum").toString())
        .contains("FP-01", "FP-03").doesNotContain("FP-02");
    assertThat(proposeRequest.messages().get(0).toString()).doesNotContain("FP-02");
  }

  /** FR-15: findings the Judge rejects never reach an action. */
  @Test
  void actionsUseOnlyVerifiedFindings() {
    var packet = TestPackets.missingIdProof();
    var harness = new ReviewHarness(testKit, new FakePlugin(), ReviewerScripts.happyPath(packet),
        ScriptedApprover.approving(), TestSettings.create(out), Clock.systemUTC(), SessionEdgeCasesTest::rejectLlmFindings);

    var report = harness.review(packet);

    assertThat(report.findings()).filteredOn(f -> f.origin() == Origin.LLM)
        .singleElement().satisfies(f -> assertThat(f.status()).isEqualTo(FindingStatus.REJECTED));
    assertThat(report.actions()).singleElement()
        .satisfies(a -> assertThat(a.findingIds()).containsExactly("FP-01:presence#1"));
  }

  private static akka.actor.typed.Behavior<JudgeActor.Command> rejectLlmFindings(Trajectory t) {
    return Behaviors.receive(JudgeActor.Command.class)
        .onMessage(JudgeActor.Verify.class, m -> {
          List<Finding> judged = m.findings().stream()
              .map(f -> f.withVerdict(f.origin() == Origin.LLM ? FindingStatus.REJECTED : FindingStatus.VERIFIED, "test"))
              .toList();
          m.replyTo().tell(StatusReply.success(new JudgeActor.Verdicts(judged)));
          return Behaviors.same();
        })
        .build();
  }

  /** FR-03: the same packet reviewed "on a different day" gives the same rule results. */
  @Test
  void ruleResultsDoNotDependOnTheClock() throws Exception {
    var packet = TestPackets.missingIdProof();
    List<List<Object>> runs = new java.util.ArrayList<>();
    for (String day : List.of("2026-01-01T09:00:00Z", "2031-07-15T23:00:00Z")) {
      var clock = Clock.fixed(Instant.parse(day), ZoneOffset.UTC);
      var harness = new ReviewHarness(testKit, new FakePlugin(),
          new FakeLlmClient().thenRespond(ReviewerScripts.recordAll(packet)).thenRespond(ReviewerScripts.submitNothing()),
          ScriptedApprover.rejecting(), TestSettings.create(out), clock, JudgeActor::stub);
      var report = harness.review(packet);
      assertThat(report.startedAt()).isEqualTo(Instant.parse(day));
      runs.add(ReviewHarness.trajectory(report).stream()
          .filter(e -> e.eventType() == EventType.RULE_RESULT).map(TrajectoryEvent::payload).map(Object.class::cast).toList());
    }
    assertThat(runs.get(0)).isNotEmpty().isEqualTo(runs.get(1));
  }

  /** NFR-01: a decision that arrives after the session stopped waiting is never recorded as APPROVED. */
  @Test
  void lateApprovalIsIgnored() throws Exception {
    var packet = TestPackets.missingIdProof();
    var late = new ScriptedApprover(a -> CompletableFuture.supplyAsync(() -> Decision.approved("late person"),
        CompletableFuture.delayedExecutor(600, TimeUnit.MILLISECONDS)));
    var harness = new ReviewHarness(testKit, new FakePlugin(), ReviewerScripts.happyPath(packet), late,
        TestSettings.create(out, "timeouts.approval = 200ms"));

    var report = harness.review(packet);
    Thread.sleep(900); // let the late answer arrive

    assertThat(report.actions()).singleElement()
        .satisfies(a -> assertThat(a.status()).isEqualTo(ActionStatus.PENDING_APPROVAL));
    var events = ReviewHarness.trajectory(report);
    assertThat(events).noneMatch(e -> e.eventType() == EventType.APPROVAL_DECIDED);
    assertThat(events).noneMatch(e -> String.valueOf(e.payload()).contains("APPROVED"));
  }

  /** FR-01: a document type the plugin doesn't define is rejected before any LLM call. */
  @Test
  void unknownDocumentTypeIsRejected() {
    var llm = new FakeLlmClient();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));

    var result = harness.submit(TestPackets.packet("p").document("d1", "id_prooof", "x").build(), Duration.ofSeconds(3));

    assertThat(result).isInstanceOfSatisfying(ReviewSupervisor.Rejected.class,
        r -> assertThat(r.reason()).contains("d1 has type 'id_prooof'").contains("id_proof"));
    assertThat(llm.callCount()).isZero();
  }
}
