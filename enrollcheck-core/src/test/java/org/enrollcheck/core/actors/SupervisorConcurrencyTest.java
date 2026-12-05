package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.SessionStatus;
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

/** FR-07: sessions run concurrently, never more than sessions.max-concurrent; the rest wait their turn. */
class SupervisorConcurrencyTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  /** Answers every call after a delay and records how many calls were in flight at once. */
  static final class SlowLlm implements LlmClient {
    final FakeLlmClient inner = new FakeLlmClient().otherwise(req -> ReviewerScripts.submitNothing());
    final AtomicInteger inFlight = new AtomicInteger();
    final AtomicInteger maxInFlight = new AtomicInteger();

    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
      return inner.complete(request).thenCompose(r -> CompletableFuture.supplyAsync(() -> {
        inFlight.decrementAndGet();
        return r;
      }, CompletableFuture.delayedExecutor(150, TimeUnit.MILLISECONDS)));
    }

    @Override
    public String model() {
      return inner.model();
    }
  }

  @Test
  void neverRunsMoreThanTheLimitAndFinishesEveryPacket() {
    var llm = new SlowLlm();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out, "sessions.max-concurrent = 2"));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    for (int i = 0; i < 6; i++) {
      var packet = TestPackets.packet("p" + i).document("d1", "request_form", "Holder: A").build();
      harness.supervisor().tell(new ReviewSupervisor.SubmitPacket(packet, ReviewConfig.LLM_ONLY, probe.getRef()));
    }
    List<ReviewSupervisor.SubmitResult> results = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      results.add(probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, Duration.ofSeconds(10)));
    }
    assertThat(results).allSatisfy(r -> assertThat(r).isInstanceOfSatisfying(ReviewSupervisor.ReviewDone.class,
        d -> assertThat(d.report().status()).isEqualTo(SessionStatus.COMPLETED)));
    assertThat(llm.inner.callCount()).isEqualTo(6);
    assertThat(llm.maxInFlight.get()).as("sessions in flight at once").isEqualTo(2);
    // FR-06: no session remains. A session replies before it stops, so wait for the stop (as EndToEndReviewTest does).
    testKit.createTestProbe().awaitAssert(Duration.ofSeconds(3), () -> {
      assertThat(harness.activeSessions()).isZero();
      return null;
    });
  }
  /** DR-06: after StopAccepting, new packets and packets still queued are refused; running ones go on. */
  @Test
  void afterStopAcceptingNewAndQueuedPacketsAreRefused() {
    var llm = new SlowLlm();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out, "sessions.max-concurrent = 1"));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    for (int i = 0; i < 3; i++) {
      var packet = TestPackets.packet("s" + i).document("d1", "request_form", "Holder: A").build();
      harness.supervisor().tell(new ReviewSupervisor.SubmitPacket(packet, ReviewConfig.LLM_ONLY, probe.getRef()));
    }
    var done = testKit.<akka.Done>createTestProbe();
    harness.supervisor().tell(new ReviewSupervisor.StopAccepting(done.getRef()));
    done.expectMessage(Duration.ofSeconds(5), akka.Done.getInstance());
    var late = TestPackets.packet("late").document("d1", "request_form", "Holder: A").build();
    harness.supervisor().tell(new ReviewSupervisor.SubmitPacket(late, ReviewConfig.LLM_ONLY, probe.getRef()));

    List<ReviewSupervisor.SubmitResult> results = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      results.add(probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, Duration.ofSeconds(10)));
    }
    assertThat(results).filteredOn(r -> r instanceof ReviewSupervisor.Rejected).hasSize(3)
        .allSatisfy(r -> assertThat(((ReviewSupervisor.Rejected) r).reason())
            .isEqualTo(ReviewSupervisor.SHUTTING_DOWN));
    assertThat(results).filteredOn(r -> r instanceof ReviewSupervisor.ReviewDone).as("the running one finished")
        .hasSize(1);
  }
}
