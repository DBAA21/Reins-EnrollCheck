package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.store.OrgId;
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
 * DR-16: stopping an organization ends its running review and its queued ones, refuses its later packets, and lets
 * the other organization's review run.
 */
class SupervisorStopOrganizationTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  /** The first call never answers (the running review of A); every later one answers at once. */
  static final class FirstCallHangs implements LlmClient {
    final FakeLlmClient inner = new FakeLlmClient().otherwise(req -> ReviewerScripts.submitNothing());
    final AtomicInteger calls = new AtomicInteger();

    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      return calls.incrementAndGet() == 1 ? new CompletableFuture<>() : inner.complete(request);
    }

    @Override
    public String model() {
      return inner.model();
    }
  }

  @Test
  void stopsTheOrganizationsReviewsAndRefusesItsNextOnes() {
    var llm = new FirstCallHangs();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out, "sessions.max-concurrent = 1"));
    OrgId a = OrgId.random();
    OrgId b = OrgId.random();
    var a1 = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    var a2 = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    var b1 = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    harness.supervisor().tell(ReviewSupervisor.SubmitPacket.of(a, packet("a1"), ReviewConfig.LLM_ONLY, a1.getRef()));
    harness.supervisor().tell(ReviewSupervisor.SubmitPacket.of(a, packet("a2"), ReviewConfig.LLM_ONLY, a2.getRef()));
    harness.supervisor().tell(ReviewSupervisor.SubmitPacket.of(b, packet("b1"), ReviewConfig.LLM_ONLY, b1.getRef()));
    DurableFixture.eventually(() -> llm.calls.get() == 1);

    var stopped = testKit.<Integer>createTestProbe();
    harness.supervisor().tell(new ReviewSupervisor.StopOrganization(a, stopped.getRef()));
    assertThat(stopped.receiveMessage(Duration.ofSeconds(5))).as("the running session").isEqualTo(1);
    for (var p : java.util.List.of(a1, a2)) {
      assertThat(p.expectMessageClass(ReviewSupervisor.Rejected.class, Duration.ofSeconds(5)).reason())
          .isEqualTo(ReviewSupervisor.ORGANIZATION_DELETED);
    }
    assertThat(b1.expectMessageClass(ReviewSupervisor.ReviewDone.class, Duration.ofSeconds(10))).isNotNull();

    var a3 = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    harness.supervisor().tell(ReviewSupervisor.SubmitPacket.of(a, packet("a3"), ReviewConfig.LLM_ONLY, a3.getRef()));
    assertThat(a3.expectMessageClass(ReviewSupervisor.Rejected.class, Duration.ofSeconds(5)).reason())
        .isEqualTo(ReviewSupervisor.ORGANIZATION_DELETED);
    a1.expectNoMessage(Duration.ofMillis(200));
    var active = testKit.<Integer>createTestProbe();
    harness.supervisor().tell(new ReviewSupervisor.ActiveSessions(active.getRef()));
    assertThat(active.receiveMessage(Duration.ofSeconds(5))).isZero();
  }

  private static org.enrollcheck.api.model.Packet packet(String id) {
    return TestPackets.packet(id).document("d1", "request_form", "Holder: A").build();
  }
}
