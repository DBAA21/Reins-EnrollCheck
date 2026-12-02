package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-17 end to end: an action nobody decides on is reminded, escalated, and never executed. */
class SessionApprovalTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void escalatedActionIsNeverExecuted() throws Exception {
    var packet = TestPackets.missingIdProof();
    var approver = ScriptedApprover.silent();
    var harness = new ReviewHarness(testKit, new FakePlugin(), ReviewerScripts.happyPath(packet), approver,
        TestSettings.create(out, "approval.remind-every = 100ms", "approval.max-reminders = 2",
            "approval.escalate-after = 100ms"));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.actions()).singleElement().satisfies(a -> {
      assertThat(a.status()).isEqualTo(ActionStatus.ESCALATED);
      assertThat(a.decidedBy()).isEqualTo(ApprovalActor.ESCALATED_BY);
    });
    var types = ReviewHarness.eventTypes(report);
    assertThat(types).containsSubsequence(EventType.APPROVAL_REQUESTED, EventType.REMINDER, EventType.REMINDER,
        EventType.ESCALATED, EventType.SESSION_COMPLETED);
    assertThat(types.stream().filter(t -> t == EventType.REMINDER)).hasSize(2);
    assertThat(types).doesNotContain(EventType.APPROVAL_DECIDED, EventType.ACTION_EXECUTED);
    assertThat(out.resolve("outbox")).doesNotExist();
    assertThat(org.enrollcheck.core.report.ApprovalAudit.violations(Path.of(report.trajectoryPath()))).isEmpty();
  }
}
