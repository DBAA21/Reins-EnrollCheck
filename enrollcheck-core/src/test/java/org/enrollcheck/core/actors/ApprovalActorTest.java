package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** FR-16 and NFR-01: approve, reject, approver failure never approves, unlisted types are denied. */
class ApprovalActorTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  private static final Action REMINDER =
      new Action("a1", "reminder_email", "holder", "draft", List.of("f1"), ActionStatus.PENDING_APPROVAL, null);

  private final TestProbe<TrajectoryLogger.Command> log = testKit.createTestProbe();

  private ApprovalActor.ApprovalDecision decide(Approver approver, Action action) {
    var actor = testKit.spawn(ApprovalActor.create(approver, Clock.systemUTC()));
    TestProbe<ApprovalActor.ApprovalDecision> reply = testKit.createTestProbe();
    actor.tell(new ApprovalActor.RequestApproval(
        "p-1", action, Set.of("reminder_email"), new Trajectory(log.getRef(), "approval"), reply.getRef()));
    return reply.receiveMessage();
  }

  @Test
  void approved() {
    var d = decide(ScriptedApprover.approving(), REMINDER);
    assertThat(d.outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.APPROVED);
    assertThat(d.decidedBy()).isEqualTo("tester");
    assertThat(((TrajectoryLogger.Log) log.receiveMessage()).type()).isEqualTo(EventType.APPROVAL_REQUESTED);
    assertThat(((TrajectoryLogger.Log) log.receiveMessage()).type()).isEqualTo(EventType.APPROVAL_DECIDED);
  }

  @Test
  void rejected() {
    var d = decide(ScriptedApprover.rejecting(), REMINDER);
    assertThat(d.outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.REJECTED);
    assertThat(d.reason()).isEqualTo("not now");
  }

  @Test
  void approverFailureIsNeverAnApproval() {
    var d = decide(ScriptedApprover.failing(), REMINDER);
    assertThat(d.outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.NO_DECISION);
    assertThat(d.reason()).contains("console closed");
  }

  @Test
  void decisionAfterCancelIsIgnoredAndNotReported() {
    var answer = new java.util.concurrent.CompletableFuture<org.enrollcheck.core.approval.Decision>();
    var actor = testKit.spawn(ApprovalActor.create(new ScriptedApprover(a -> answer), Clock.systemUTC()));
    TestProbe<ApprovalActor.ApprovalDecision> reply = testKit.createTestProbe();
    actor.tell(new ApprovalActor.RequestApproval(
        "p-1", REMINDER, Set.of("reminder_email"), new Trajectory(log.getRef(), "approval"), reply.getRef()));
    assertThat(((TrajectoryLogger.Log) log.receiveMessage()).type()).isEqualTo(EventType.APPROVAL_REQUESTED);

    actor.tell(new ApprovalActor.Cancel("a1", "deadline passed"));
    answer.complete(org.enrollcheck.core.approval.Decision.approved("late"));

    var cancelled = (TrajectoryLogger.Log) log.receiveMessage();
    var ignored = (TrajectoryLogger.Log) log.receiveMessage();
    assertThat(cancelled.type()).isEqualTo(EventType.ERROR);
    assertThat(ignored.type()).isEqualTo(EventType.ERROR);
    assertThat(ignored.payload().get("cause").toString()).contains("late decision ignored");
    reply.expectNoMessage(java.time.Duration.ofMillis(200));
  }

  @Test
  void unlistedActionTypeIsDeniedWithoutAskingAHuman() {
    var approver = ScriptedApprover.approving();
    var sms = new Action("a2", "send_sms", "holder", "draft", List.of("f1"), ActionStatus.PENDING_APPROVAL, null);

    var d = decide(approver, sms);

    assertThat(d.outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.REJECTED);
    assertThat(d.decidedBy()).isEqualTo(ApprovalActor.DENIED_BY);
    assertThat(approver.asked()).isEmpty();
  }
}
