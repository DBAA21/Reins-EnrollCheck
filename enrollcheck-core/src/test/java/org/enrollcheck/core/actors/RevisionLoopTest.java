package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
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
 * FR-13, FR-14, FR-15: rejected LLM findings go back to the Reviewer at most twice; after that they are
 * UNVERIFIED and still reported. Every finding ends with exactly one final VERDICT event.
 *
 * <p>The packet is {@link TestPackets#missingIdProof()}: the rule finding {@code FP-01:presence#1}
 * (MISSING) and the Reviewer's {@code llm#1} (INCONSISTENT, quoting "Holder: Alex Sample").
 */
class RevisionLoopTest {

  private static final ActorTestKit testKit = ActorTestKit.create();
  static final String RULE = "FP-01:presence#1";
  static final String LLM = "llm#1";

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  final Packet packet = TestPackets.missingIdProof();

  /**
   * The happy-path Reviewer; {@code judge} decides each verdict from (the Judge call number, from 1;
   * the finding id); {@code revise} answers each REVIEWER_REVISE request.
   */
  private FakeLlmClient script(BiFunction<Integer, String, String> judge, Function<LlmRequest, LlmResponse> revise) {
    AtomicInteger judgeCalls = new AtomicInteger();
    FakeLlmClient happy = ReviewerScripts.happyPath(packet, req -> {
      int n = judgeCalls.incrementAndGet();
      return JudgeScripts.answer(req, id -> judge.apply(n, id));
    });
    return new FakeLlmClient().otherwise(req -> req.purpose() == Purpose.REVIEWER_REVISE
        ? revise.apply(req) : happy.complete(req).toCompletableFuture().join());
  }

  static LlmResponse revise(String id, String quote) {
    return FakeLlmClient.tools(toolUse("submit_revisions", """
        {"revisions":[{"findingId":"%s","decision":"revise","finding":{"type":"INCONSISTENT",
          "summary":"The documents disagree.","description":"The signature line names a different holder",
          "evidence":[{"documentId":"d1","page":1,"quote":"%s"}],
          "citations":["permit-rules#section-3-requests"]}}]}""".formatted(id, quote)));
  }

  static LlmResponse withdraw(String id) {
    return FakeLlmClient.tools(toolUse("submit_revisions",
        "{\"revisions\":[{\"findingId\":\"" + id + "\",\"decision\":\"withdraw\"}]}"));
  }

  private ReviewReport review(FakeLlmClient llm, String... overrides) {
    return ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.rejecting(),
        TestSettings.create(out, overrides)).review(packet);
  }

  private static long calls(FakeLlmClient llm, Purpose p) {
    return llm.requests().stream().filter(r -> r.purpose() == p).count();
  }

  private static Map<String, Finding> byId(ReviewReport r) {
    return r.findings().stream().collect(Collectors.toMap(Finding::findingId, f -> f));
  }

  /** FR-13: every finding ends with exactly one final VERDICT event, whose status is the reported one. */
  private static void assertOneFinalVerdictEach(ReviewReport report) throws Exception {
    List<TrajectoryEvent> finals = ReviewHarness.trajectory(report).stream()
        .filter(e -> e.eventType() == EventType.VERDICT && Boolean.TRUE.equals(e.payload().get("final"))).toList();
    for (Finding f : report.findings()) {
      assertThat(finals).filteredOn(e -> f.findingId().equals(e.payload().get("findingId")))
          .as("final verdicts of %s", f.findingId())
          .singleElement().satisfies(e -> assertThat(e.payload()).containsEntry("status", f.status().name()));
    }
  }

  @Test
  void revisedFindingIsVerifiedInRoundOne() throws Exception {
    var llm = script((call, id) -> call == 1 && id.equals(LLM) ? "REJECTED" : "VERIFIED",
        req -> revise(LLM, "Signed: Alex Sample"));

    var report = review(llm);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(byId(report).get(LLM)).satisfies(f -> {
      assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED);
      assertThat(f.evidence()).singleElement().satisfies(e -> assertThat(e.quote()).isEqualTo("Signed: Alex Sample"));
    });
    assertThat(calls(llm, Purpose.REVIEWER_REVISE)).isEqualTo(1);
    assertThat(calls(llm, Purpose.JUDGE)).isEqualTo(2);
    var secondJudge = llm.requests().stream().filter(r -> r.purpose() == Purpose.JUDGE).toList().get(1);
    assertThat(JudgeScripts.offeredIds(secondJudge)).as("only the revised finding is judged again").containsExactly(LLM);
    var revise = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_REVISE).findFirst().orElseThrow();
    assertThat(revise.messages().get(0).toString()).contains("Why it was rejected: the page does not show it");
    assertThat(report.actions()).singleElement()
        .satisfies(a -> assertThat(a.findingIds()).containsExactlyInAnyOrder(RULE, LLM));
    assertThat(ReviewHarness.trajectory(report)).filteredOn(e -> e.eventType() == EventType.FINDING_PROPOSED)
        .anySatisfy(e -> assertThat(e.payload()).containsEntry("round", 1));
    assertOneFinalVerdictEach(report);
  }

  @Test
  void stillRejectedAfterTwoRoundsIsUnverifiedAndReported() throws Exception {
    var llm = script((call, id) -> id.equals(LLM) ? "REJECTED" : "VERIFIED", req -> revise(LLM, "Holder: Alex Sample"));

    var report = review(llm);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(calls(llm, Purpose.REVIEWER_REVISE)).isEqualTo(2);
    assertThat(calls(llm, Purpose.JUDGE)).isEqualTo(3);
    assertThat(byId(report).get(LLM).status()).isEqualTo(FindingStatus.UNVERIFIED);
    assertThat(report.counts()).containsEntry("unverified", 1).containsEntry("verified", 1);
    // FR-15: the action is built only from the VERIFIED rule finding.
    assertThat(report.actions()).singleElement().satisfies(a -> assertThat(a.findingIds()).containsExactly(RULE));
    assertOneFinalVerdictEach(report);
  }

  @Test
  void withdrawnFindingEndsRejected() throws Exception {
    var llm = script((call, id) -> id.equals(LLM) ? "REJECTED" : "VERIFIED", req -> withdraw(LLM));

    var report = review(llm);

    assertThat(calls(llm, Purpose.JUDGE)).as("a withdrawn finding is not judged again").isEqualTo(1);
    assertThat(byId(report).get(LLM)).satisfies(f -> {
      assertThat(f.status()).isEqualTo(FindingStatus.REJECTED);
      assertThat(f.verdictReason()).startsWith("withdrawn by the reviewer");
    });
    assertThat(report.counts()).containsEntry("rejected", 1);
    assertThat(report.actions()).singleElement().satisfies(a -> assertThat(a.findingIds()).containsExactly(RULE));
    assertThat(ReviewHarness.trajectory(report)).filteredOn(e -> e.eventType() == EventType.VERDICT
            && LLM.equals(e.payload().get("findingId")) && Boolean.TRUE.equals(e.payload().get("final")))
        .singleElement().satisfies(e -> assertThat(e.payload()).containsEntry("by", "reviewer-withdrawal"));
    assertOneFinalVerdictEach(report);
  }

  @Test
  void rejectedRuleFindingGoesToTheHumanWithoutRevision() throws Exception {
    var llm = script((call, id) -> id.equals(RULE) ? "REJECTED" : "VERIFIED", req -> {
      throw new AssertionError("a rule finding is never sent for revision");
    });

    var report = review(llm);

    assertThat(calls(llm, Purpose.REVIEWER_REVISE)).isZero();
    assertThat(byId(report).get(RULE).status()).isEqualTo(FindingStatus.UNVERIFIED);
    assertThat(report.actions()).singleElement().satisfies(a -> assertThat(a.findingIds()).containsExactly(LLM));
    assertOneFinalVerdictEach(report);
  }

  @Test
  void invalidRevisionGetsOneCorrection() throws Exception {
    AtomicInteger reviseCalls = new AtomicInteger();
    var llm = script((call, id) -> call == 1 && id.equals(LLM) ? "REJECTED" : "VERIFIED",
        req -> reviseCalls.incrementAndGet() == 1
            ? FakeLlmClient.tools(toolUse("submit_revisions",
                "{\"revisions\":[{\"findingId\":\"" + LLM + "\",\"decision\":\"revise\"}]}"))
            : revise(LLM, "Signed: Alex Sample"));

    var report = review(llm);

    assertThat(calls(llm, Purpose.REVIEWER_REVISE)).isEqualTo(2);
    var second = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_REVISE).toList().get(1);
    assertThat(ReviewerScripts.toolResultsText(second)).contains("a revision needs the corrected finding");
    assertThat(byId(report).get(LLM).status()).isEqualTo(FindingStatus.VERIFIED);
    assertOneFinalVerdictEach(report);
  }

  @Test
  void capHitDuringRevisionEndsBudgetExceeded() throws Exception {
    // Extraction 1 + proposal 2 + Judge 1 = 4 calls; the revision would be the fifth.
    var llm = script((call, id) -> id.equals(LLM) ? "REJECTED" : "VERIFIED", req -> revise(LLM, "Signed: Alex Sample"));

    var report = review(llm, "caps.llm-calls = 4");

    assertThat(report.status()).isEqualTo(SessionStatus.BUDGET_EXCEEDED);
    assertThat(report.error()).startsWith("revision (round 1)");
    assertThat(calls(llm, Purpose.REVIEWER_REVISE)).isZero();
    assertThat(report.actions()).isEmpty();
    // FR-14: the rejected finding the Reviewer never revised goes to the human, not silently REJECTED.
    assertThat(byId(report).get(LLM)).satisfies(f -> {
      assertThat(f.status()).isEqualTo(FindingStatus.UNVERIFIED);
      assertThat(f.verdictReason()).startsWith("not revised: the session stopped at revision (round 1)");
    });
    assertOneFinalVerdictEach(report);
  }

  @Test
  void reviseThatNeverAnswersFailsAndTheFindingGoesToTheHuman() throws Exception {
    var script = script((call, id) -> id.equals(LLM) ? "REJECTED" : "VERIFIED", req -> revise(LLM, "Signed: Alex Sample"));
    org.enrollcheck.core.llm.LlmClient llm = new org.enrollcheck.core.llm.LlmClient() {
      @Override
      public java.util.concurrent.CompletionStage<LlmResponse> complete(LlmRequest request) {
        return request.purpose() == Purpose.REVIEWER_REVISE
            ? new java.util.concurrent.CompletableFuture<>() : script.complete(request);
      }

      @Override
      public String model() {
        return script.model();
      }
    };
    var report = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.rejecting(),
        TestSettings.create(out, "timeouts.reviewer = 500ms")).review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("revision (round 1)").contains("ask timeout");
    assertThat(byId(report).get(LLM).status()).isEqualTo(FindingStatus.UNVERIFIED);
    assertThat(byId(report).get(RULE).status()).isEqualTo(FindingStatus.VERIFIED);
    assertThat(report.actions()).isEmpty();
    assertOneFinalVerdictEach(report);
  }

  /** FR-12 through the loop: a revision that quotes text not in the packet is rejected by code, round after round. */
  @Test
  void aFabricatedRevisionIsRejectedByCodeUntilItIsUnverified() throws Exception {
    var llm = script((call, id) -> id.equals(LLM) ? "REJECTED" : "VERIFIED", req -> revise(LLM, "Signed: Sam Other"));

    var report = review(llm);

    assertThat(calls(llm, Purpose.JUDGE)).as("rounds 1 and 2 need no LLM call").isEqualTo(1);
    assertThat(calls(llm, Purpose.REVIEWER_REVISE)).isEqualTo(2);
    assertThat(byId(report).get(LLM)).satisfies(f -> {
      assertThat(f.status()).isEqualTo(FindingStatus.UNVERIFIED);
      assertThat(f.verdictReason()).startsWith("pre-check:");
    });
    assertThat(ReviewHarness.trajectory(report)).filteredOn(e -> e.eventType() == EventType.VERDICT
            && LLM.equals(e.payload().get("findingId")) && Boolean.TRUE.equals(e.payload().get("final")))
        .singleElement().satisfies(e -> assertThat(e.payload()).containsEntry("by", "code").containsEntry("round", 2));
    assertOneFinalVerdictEach(report);
  }

  /** The session enforces the round cap and the rule-finding policy even with a Judge that ignores lastRound. */
  @Test
  void theSessionEnforcesTheCapWhateverTheJudge() throws Exception {
    var llm = script((call, id) -> "VERIFIED", req -> revise(LLM, "Signed: Alex Sample"));
    akka.actor.typed.Behavior<JudgeActor.Command> alwaysReject = akka.actor.typed.javadsl.Behaviors
        .receive(JudgeActor.Command.class)
        .onMessage(JudgeActor.Verify.class, m -> {
          m.replyTo().tell(akka.pattern.StatusReply.success(new JudgeActor.Verdicts(m.findings().stream()
              .map(f -> f.withVerdict(FindingStatus.REJECTED, "no")).toList())));
          return akka.actor.typed.javadsl.Behaviors.same();
        })
        .build();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.rejecting(),
        TestSettings.create(out), java.time.Clock.systemUTC(), t -> alwaysReject);

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(calls(llm, Purpose.REVIEWER_REVISE)).isEqualTo(2);
    assertThat(byId(report).get(LLM).status()).isEqualTo(FindingStatus.UNVERIFIED);
    assertThat(byId(report).get(RULE).status()).as("a rule finding is never revised").isEqualTo(FindingStatus.UNVERIFIED);
    assertThat(llm.requests()).filteredOn(r -> r.purpose() == Purpose.REVIEWER_REVISE)
        .allSatisfy(r -> assertThat(JudgeScripts.offeredIds(r)).isEmpty())
        .allSatisfy(r -> assertThat(r.messages().get(0).toString()).doesNotContain(RULE));
    assertThat(report.actions()).isEmpty();
    assertOneFinalVerdictEach(report);
  }
}
