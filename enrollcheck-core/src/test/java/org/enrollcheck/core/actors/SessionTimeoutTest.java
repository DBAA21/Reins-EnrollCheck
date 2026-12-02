package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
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

/** Every ask has a timeout; a timeout becomes an ERROR event, never a hang and never an approval. */
class SessionTimeoutTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void reviewerThatNeverAnswersFailsTheSession() throws Exception {
    var llm = new FakeLlmClient().thenHang();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out, "timeouts.reviewer = 300ms"));

    var report = harness.review(TestPackets.missingIdProof());

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("extraction:").contains("ask timeout");
    var errors = ReviewHarness.trajectory(report).stream().filter(e -> e.eventType() == EventType.ERROR).toList();
    assertThat(errors).singleElement().satisfies(e -> assertThat(e.payload()).containsEntry("step", "extraction"));
  }

  @Test
  void approvalWithoutADecisionIsNotApproved() throws Exception {
    var packet = TestPackets.missingIdProof();
    var approver = ScriptedApprover.silent();
    var harness = new ReviewHarness(testKit, new FakePlugin(), ReviewerScripts.happyPath(packet), approver,
        TestSettings.create(out, "timeouts.approval = 300ms"));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.actions()).singleElement()
        .satisfies(a -> assertThat(a.status()).isEqualTo(ActionStatus.PENDING_APPROVAL));
    var types = ReviewHarness.eventTypes(report);
    assertThat(types).contains(EventType.APPROVAL_REQUESTED, EventType.ERROR)
        .doesNotContain(EventType.APPROVAL_DECIDED, EventType.ACTION_EXECUTED);
  }
}
