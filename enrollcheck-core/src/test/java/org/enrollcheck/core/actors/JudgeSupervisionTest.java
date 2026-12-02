package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.actors.JudgeFixtures.PACKET;
import static org.enrollcheck.core.actors.JudgeFixtures.llmGood;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.pattern.StatusReply;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.enrollcheck.core.llm.LlmCallException;
import org.enrollcheck.core.model.Budget;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.JudgeScripts;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SPEC section 7: the Judge restarts with backoff after an LlmClient failure and serves the next request. */
class JudgeSupervisionTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void restartsAfterAnLlmFailureAndServesTheNextVerify() {
    var llm = new FakeLlmClient().thenFail(LlmCallException.Kind.SERVER).otherwise(JudgeScripts::verifyAll);
    TestProbe<TrajectoryLogger.Command> log = testKit.createTestProbe();
    var judge = testKit.spawn(JudgeActor.supervised(new FakePlugin(), llm, TestSettings.create(out),
        new Trajectory(log.getRef(), "judge"), Duration.ofMillis(10)));
    TestProbe<StatusReply<JudgeActor.Verdicts>> reply = testKit.createTestProbe();
    var budget = new Budget(20, 40, 1.0);

    judge.tell(new JudgeActor.Verify(PACKET, List.of(llmGood("llm#1")), 0, false, budget, Usage.NONE, reply.getRef()));
    var failed = reply.receiveMessage();
    assertThat(failed.getError()).isInstanceOfSatisfying(ReviewFailure.class,
        e -> assertThat(e.kind()).isEqualTo(ReviewFailure.Kind.LLM_FAILED));

    // Messages that arrive during the backoff are stashed; the restarted Judge answers the next request.
    judge.tell(new JudgeActor.Verify(PACKET, List.of(llmGood("llm#1")), 0, false, budget, Usage.NONE, reply.getRef()));
    var ok = reply.receiveMessage(Duration.ofSeconds(3));
    assertThat(ok.isSuccess()).isTrue();
    assertThat(ok.getValue().findings()).singleElement()
        .satisfies(f -> assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED));
    assertThat(llm.callCount()).isEqualTo(2);
  }
}
