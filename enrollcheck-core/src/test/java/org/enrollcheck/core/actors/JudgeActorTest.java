package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.actors.JudgeFixtures.PACKET;
import static org.enrollcheck.core.actors.JudgeFixtures.drain;
import static org.enrollcheck.core.actors.JudgeFixtures.fabricated;
import static org.enrollcheck.core.actors.JudgeFixtures.llmGood;
import static org.enrollcheck.core.actors.JudgeFixtures.ofType;
import static org.enrollcheck.core.actors.JudgeFixtures.ruleMissing;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.pattern.StatusReply;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.Budget;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.JudgeScripts;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-12, FR-13, FR-09 pattern, FR-20, NFR-06 for the real Judge. */
class JudgeActorTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  private final TestProbe<TrajectoryLogger.Command> log = testKit.createTestProbe();

  private StatusReply<JudgeActor.Verdicts> verify(FakeLlmClient llm, List<Finding> findings, int round, boolean lastRound,
      Budget budget, Usage used) {
    var judge = testKit.spawn(JudgeActor.create(new FakePlugin(), llm, TestSettings.create(out),
        new Trajectory(log.getRef(), "judge")));
    TestProbe<StatusReply<JudgeActor.Verdicts>> reply = testKit.createTestProbe();
    judge.tell(new JudgeActor.Verify(PACKET, findings, round, lastRound, budget, used, reply.getRef()));
    return reply.receiveMessage();
  }

  private StatusReply<JudgeActor.Verdicts> verify(FakeLlmClient llm, List<Finding> findings, boolean lastRound) {
    return verify(llm, findings, 0, lastRound, new Budget(20, 40, 1.0), Usage.NONE);
  }

  private static Map<String, Finding> byId(StatusReply<JudgeActor.Verdicts> r) {
    Map<String, Finding> out = new LinkedHashMap<>();
    r.getValue().findings().forEach(f -> out.put(f.findingId(), f));
    return out;
  }

  @Test
  void fabricatedQuoteIsRejectedWithoutAnLlmCall() {
    var llm = new FakeLlmClient(); // any call would fail: the script is empty

    var r = verify(llm, List.of(fabricated("llm#1")), false);

    assertThat(llm.callCount()).isZero();
    assertThat(r.isSuccess()).isTrue();
    assertThat(byId(r).get("llm#1")).satisfies(f -> {
      assertThat(f.status()).isEqualTo(FindingStatus.REJECTED);
      assertThat(f.verdictReason()).startsWith("pre-check:").contains("is not on page 1");
    });
    var verdicts = ofType(drain(log), EventType.VERDICT);
    assertThat(verdicts).singleElement().satisfies(v -> assertThat(v.payload())
        .containsEntry("by", "code").containsEntry("verdict", "REJECTED").containsEntry("final", false));
  }

  @Test
  void oneJudgeCallVerdictsEveryFindingThatPassedThePreCheck() {
    var llm = new FakeLlmClient().otherwise(req -> JudgeScripts.answer(req,
        id -> id.equals("llm#1") ? "REJECTED" : "VERIFIED"));

    var r = verify(llm, List.of(llmGood("llm#1"), ruleMissing(), fabricated("llm#2")), false);

    assertThat(llm.callCount()).isEqualTo(1);
    var request = llm.requests().get(0);
    assertThat(request.purpose()).isEqualTo(Purpose.JUDGE);
    assertThat(JudgeScripts.offeredIds(request)).containsExactly("llm#1", "FP-01:presence#1");
    assertThat(request.messages().get(0).toString()).contains("Section 3 Requests").contains("Holder: Alex Sample");

    var judged = byId(r);
    assertThat(judged.keySet()).containsExactly("llm#1", "FP-01:presence#1", "llm#2");
    assertThat(judged.get("llm#1").status()).isEqualTo(FindingStatus.REJECTED);
    assertThat(judged.get("FP-01:presence#1").status()).isEqualTo(FindingStatus.VERIFIED);
    assertThat(judged.get("llm#2").status()).isEqualTo(FindingStatus.REJECTED);
    assertThat(r.getValue().usage().llmCalls()).isEqualTo(1);

    var logs = drain(log);
    assertThat(ofType(logs, EventType.VERDICT)).extracting(v -> v.payload().get("findingId") + "/" + v.payload().get("by")
        + "/" + v.payload().get("final"))
        .containsExactly("llm#1/judge/false", "FP-01:presence#1/judge/true", "llm#2/code/false");
    // FR-20: one LLM_REQUEST per call made.
    assertThat(ofType(logs, EventType.LLM_REQUEST)).hasSize(llm.callCount());
    assertThat(ofType(logs, EventType.LLM_RESPONSE)).singleElement()
        .satisfies(l -> assertThat(l.inputTokens()).isEqualTo(100L));
  }

  @Test
  void rejectedRuleFindingsAndLastRoundRejectionsAreUnverified() {
    var llm = new FakeLlmClient().otherwise(req -> JudgeScripts.answer(req, id -> "REJECTED"));

    var firstRound = byId(verify(llm, List.of(llmGood("llm#1"), ruleMissing()), false));
    assertThat(firstRound.get("llm#1").status()).as("revisable").isEqualTo(FindingStatus.REJECTED);
    assertThat(firstRound.get("FP-01:presence#1").status()).as("a rule can't be revised").isEqualTo(FindingStatus.UNVERIFIED);

    var lastRound = byId(verify(llm, List.of(llmGood("llm#1")), true));
    assertThat(lastRound.get("llm#1").status()).isEqualTo(FindingStatus.UNVERIFIED);
  }

  @Test
  void invalidVerdictsGetOneCorrection() {
    // Schema-valid, but one finding has no verdict.
    var llm = new FakeLlmClient()
        .thenRespond(JudgeScripts.verdicts(Map.of("llm#1", "VERIFIED")))
        .otherwise(JudgeScripts::verifyAll);

    var r = verify(llm, List.of(llmGood("llm#1"), ruleMissing()), false);

    assertThat(r.isSuccess()).isTrue();
    assertThat(byId(r).values()).allSatisfy(f -> assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED));
    assertThat(llm.callCount()).isEqualTo(2);
    var second = llm.requests().get(1);
    assertThat(second.messages()).hasSize(3);
    assertThat(second.messages().get(2).toString()).contains("only retry").contains("no verdict for FP-01:presence#1");
    assertThat(ofType(drain(log), EventType.LLM_REQUEST)).hasSize(2);
  }

  @Test
  void verdictsStillInvalidAfterTheCorrectionFailTheRequest() {
    var llm = new FakeLlmClient().otherwise(req -> FakeLlmClient.endTurn("looks fine"));

    var r = verify(llm, List.of(llmGood("llm#1")), false);

    assertThat(r.isError()).isTrue();
    assertThat(r.getError()).isInstanceOfSatisfying(ReviewFailure.class,
        e -> assertThat(e.kind()).isEqualTo(ReviewFailure.Kind.INVALID_OUTPUT));
    assertThat(llm.callCount()).isEqualTo(2);
    assertThat(ofType(drain(log), EventType.ERROR)).singleElement()
        .satisfies(e -> assertThat(e.payload().get("cause").toString()).startsWith("INVALID_OUTPUT"));
  }

  @Test
  void aReachedCapStopsTheJudgeBeforeItsCall() {
    var llm = new FakeLlmClient();

    var r = verify(llm, List.of(llmGood("llm#1")), 0, false, new Budget(3, 40, 1.0), new Usage(3, 0, 0, 0, 0));

    assertThat(llm.callCount()).isZero();
    assertThat(r.getError()).isInstanceOfSatisfying(ReviewFailure.class,
        e -> assertThat(e.kind()).isEqualTo(ReviewFailure.Kind.BUDGET_EXCEEDED));
    assertThat(ofType(drain(log), EventType.BUDGET_EXCEEDED)).hasSize(1);
  }
}
