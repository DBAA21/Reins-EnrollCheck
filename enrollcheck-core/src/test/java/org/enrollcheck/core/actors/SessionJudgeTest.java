package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.llm.LlmCallException;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.SessionStatus;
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

/** The real Judge inside a FULL session: verdicts, usage and failures (FR-13, FR-20, FR-23). */
class SessionJudgeTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void realJudgeVerdictsReachTheReport() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = ReviewerScripts.happyPath(packet, JudgeScripts::verifyAll);
    var harness = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.rejecting(),
        TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).hasSize(2).allSatisfy(f -> {
      assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED);
      assertThat(f.verdictReason()).isEqualTo("the page shows it");
    });
    // Extraction, search, submit, then one Judge call; the report's usage includes the Judge.
    assertThat(llm.callCount()).isEqualTo(4);
    assertThat(llm.requests().get(3).purpose()).isEqualTo(Purpose.JUDGE);
    assertThat(report.usage().llmCalls()).isEqualTo(4);
    var events = ReviewHarness.trajectory(report);
    assertThat(events.stream().filter(e -> e.eventType() == EventType.LLM_REQUEST)).hasSize(llm.callCount());
    assertThat(events.stream().filter(e -> e.eventType() == EventType.VERDICT))
        .hasSize(2).allSatisfy(e -> assertThat(e.payload()).containsEntry("final", true).containsEntry("by", "judge"));
    assertThat(report.actions()).singleElement();
  }

  @Test
  void judgeThatNeverAnswersFailsTheSession() throws Exception {
    var packet = TestPackets.missingIdProof();
    LlmClient llm = judgeAnswers(ReviewerScripts.happyPath(packet), new CompletableFuture<>());
    var harness = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out, "timeouts.judge = 300ms"));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("judge").contains("ask timeout");
    assertThat(report.findings()).isNotEmpty().allSatisfy(f -> assertThat(f.status()).isEqualTo(FindingStatus.PROPOSED));
    assertThat(report.actions()).isEmpty();
    var types = ReviewHarness.eventTypes(report);
    assertThat(types).contains(EventType.ERROR)
        .doesNotContain(EventType.VERDICT, EventType.ACTION_PROPOSED, EventType.APPROVAL_REQUESTED);
  }

  @Test
  void judgeLlmFailureFailsTheSession() throws Exception {
    var packet = TestPackets.missingIdProof();
    LlmClient llm = judgeAnswers(ReviewerScripts.happyPath(packet),
        CompletableFuture.failedFuture(new LlmCallException(LlmCallException.Kind.SERVER, "scripted failure")));
    var harness = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("judge").contains("LLM_FAILED");
    assertThat(report.actions()).isEmpty();
  }

  /** The Reviewer's calls go to {@code reviewer}; every Judge call gets {@code judge}. */
  private static LlmClient judgeAnswers(FakeLlmClient reviewer, CompletableFuture<LlmResponse> judge) {
    return new LlmClient() {
      @Override
      public CompletionStage<LlmResponse> complete(LlmRequest request) {
        return request.purpose() == Purpose.JUDGE ? judge : reviewer.complete(request);
      }

      @Override
      public String model() {
        return reviewer.model();
      }
    };
  }
}
