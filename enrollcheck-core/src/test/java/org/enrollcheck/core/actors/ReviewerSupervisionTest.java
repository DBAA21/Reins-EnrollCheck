package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.pattern.StatusReply;
import java.nio.file.Path;
import java.time.Duration;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.llm.LlmCallException;
import org.enrollcheck.core.llm.RetryingLlmClient;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.Usage;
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

/** Supervision after LlmClient failures, and FR-23: a failing client yields a FAILED report, not a hang. */
class ReviewerSupervisionTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void reviewerRepliesWithTheErrorAndIsRestartedNotStopped() {
    var plugin = new FakePlugin();
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenFail(LlmCallException.Kind.INVALID_REQUEST)
        .thenRespond(ReviewerScripts.recordAll(packet));
    TestProbe<TrajectoryLogger.Command> log = testKit.createTestProbe();
    var trajectory = new Trajectory(log.getRef(), "test");
    var retriever = testKit.spawn(RetrieverActor.create(plugin.id(), new InMemoryKnowledgeStore(plugin), trajectory));
    var settings = TestSettings.create(out);
    var reviewer = testKit.spawn(ReviewerActor.supervised(plugin, llm, retriever, settings, trajectory, Duration.ofMillis(10)));
    TestProbe<StatusReply<ReviewerActor.Extraction>> probe = testKit.createTestProbe();

    reviewer.tell(new ReviewerActor.ExtractFields(packet, settings.caps(), Usage.NONE, probe.getRef()));
    var first = probe.receiveMessage();
    assertThat(first.isError()).isTrue();
    assertThat(first.getError()).isInstanceOfSatisfying(ReviewFailure.class,
        f -> assertThat(f.kind()).isEqualTo(ReviewFailure.Kind.LLM_FAILED));

    // A stopped actor would never answer. The restarted one does, with fresh state.
    reviewer.tell(new ReviewerActor.ExtractFields(packet, settings.caps(), Usage.NONE, probe.getRef()));
    var second = probe.receiveMessage(Duration.ofSeconds(3));
    assertThat(second.isSuccess()).isTrue();
    assertThat(second.getValue().documents()).containsKey("d1");
  }

  @Test
  void transientFailuresAreRetriedAndTheSessionCompletes() throws Exception {
    var packet = TestPackets.missingIdProof();
    var fake = new FakeLlmClient().failTimes(2, LlmCallException.Kind.RATE_LIMIT);
    var happy = ReviewerScripts.happyPath(packet);
    fake.otherwise(req -> happy.complete(req).toCompletableFuture().join());
    var llm = new RetryingLlmClient(fake, 3, Duration.ofMillis(5));
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    // FR-20: every call made, retries included, has an LLM_REQUEST event.
    assertThat(fake.callCount()).isEqualTo(5);
    assertThat(ReviewHarness.eventTypes(report).stream().filter(t -> t == EventType.LLM_REQUEST).count())
        .isEqualTo(fake.callCount());
  }

  @Test
  void aFailingClientGivesAFailedPartialReport() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenFail(LlmCallException.Kind.SERVER);
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("proposal:").contains("LLM_FAILED");
    assertThat(report.findings()).as("rule findings made before the failure are kept")
        .extracting(f -> f.type()).containsExactly(FindingType.MISSING);
    assertThat(report.actions()).as("nothing is proposed after a failure").isEmpty();
    assertThat(ReviewHarness.eventTypes(report)).contains(EventType.ERROR).endsWith(EventType.SESSION_COMPLETED);
  }
}
