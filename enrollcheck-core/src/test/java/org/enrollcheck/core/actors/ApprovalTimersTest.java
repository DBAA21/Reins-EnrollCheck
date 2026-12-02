package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.ManualTime;
import akka.actor.testkit.typed.javadsl.TestProbe;
import com.typesafe.config.ConfigFactory;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * FR-17 with manual time: a pending approval gets a reminder at a fixed delay, escalates after the
 * last one, and a timeout never approves (NFR-01).
 */
class ApprovalTimersTest {

  private static final ActorTestKit testKit =
      ActorTestKit.create(ManualTime.config().withFallback(ConfigFactory.load()));
  private static final ManualTime time = ManualTime.get(testKit.system());

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  static final ApprovalTiming TIMING = new ApprovalTiming(Duration.ofSeconds(10), 2, Duration.ofSeconds(10));
  static final Action REMINDER =
      new Action("a1", "reminder_email", "holder", "draft", List.of("f1"), ActionStatus.PENDING_APPROVAL, null);

  /** Hands out one open future per decide() call, in order; records reminders and escalations. */
  static final class ManualApprover implements Approver {
    final Deque<CompletableFuture<Decision>> answers = new ArrayDeque<>();
    final List<Integer> reminders = new CopyOnWriteArrayList<>();
    final AtomicInteger escalations = new AtomicInteger();

    @Override
    public synchronized CompletionStage<Decision> decide(String packetId, Action action) {
      var f = new CompletableFuture<Decision>();
      answers.addLast(f);
      return f;
    }

    /** The next decide() call's future, waiting until the actor has made that call. */
    CompletableFuture<Decision> next() {
      long until = System.nanoTime() + 3_000_000_000L;
      while (System.nanoTime() < until) {
        synchronized (this) {
          if (!answers.isEmpty()) {
            return answers.pollFirst();
          }
        }
        Thread.onSpinWait();
      }
      throw new AssertionError("decide() was not called");
    }

    @Override
    public void remind(String packetId, Action action, int n) {
      reminders.add(n);
    }

    @Override
    public void escalated(String packetId, Action action) {
      escalations.incrementAndGet();
    }
  }

  private final TestProbe<TrajectoryLogger.Command> log = testKit.createTestProbe();

  private TrajectoryLogger.Log nextLog() {
    return (TrajectoryLogger.Log) log.receiveMessage();
  }

  private void request(akka.actor.typed.ActorRef<ApprovalActor.Command> actor,
      TestProbe<ApprovalActor.ApprovalDecision> reply) {
    actor.tell(new ApprovalActor.RequestApproval("p-1", REMINDER, Set.of("reminder_email"),
        new Trajectory(log.getRef(), "approval"), reply.getRef()));
  }

  @Test
  void silentApproverGetsRemindersThenEscalatesAndNothingIsApproved() {
    var approver = new ManualApprover();
    var actor = testKit.spawn(ApprovalActor.create(approver, Clock.systemUTC(), TIMING));
    TestProbe<ApprovalActor.ApprovalDecision> reply = testKit.createTestProbe();

    request(actor, reply);
    assertThat(nextLog().type()).isEqualTo(EventType.APPROVAL_REQUESTED);

    time.timePasses(Duration.ofSeconds(9));
    log.expectNoMessage(Duration.ofMillis(100));
    time.timePasses(Duration.ofSeconds(1));
    assertThat(nextLog()).satisfies(l -> {
      assertThat(l.type()).isEqualTo(EventType.REMINDER);
      assertThat(l.payload()).containsEntry("reminder", 1).containsEntry("of", 2);
    });
    time.timePasses(Duration.ofSeconds(10));
    assertThat(nextLog()).satisfies(l -> assertThat(l.payload()).containsEntry("reminder", 2));
    reply.expectNoMessage(Duration.ofMillis(100));

    time.timePasses(Duration.ofSeconds(10));
    assertThat(nextLog().type()).isEqualTo(EventType.ESCALATED);
    var d = reply.receiveMessage();
    assertThat(d.outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.ESCALATED);
    assertThat(d.decidedBy()).isEqualTo(ApprovalActor.ESCALATED_BY);
    assertThat(approver.reminders).containsExactly(1, 2);
    assertThat(approver.escalations).hasValue(1);

    // No further reminders or escalations once it is over.
    time.timePasses(Duration.ofMinutes(5));
    log.expectNoMessage(Duration.ofMillis(100));
    reply.expectNoMessage(Duration.ofMillis(100));
  }

  @Test
  void decisionAfterOneReminderStopsTheTimers() {
    var approver = new ManualApprover();
    var actor = testKit.spawn(ApprovalActor.create(approver, Clock.systemUTC(), TIMING));
    TestProbe<ApprovalActor.ApprovalDecision> reply = testKit.createTestProbe();

    request(actor, reply);
    assertThat(nextLog().type()).isEqualTo(EventType.APPROVAL_REQUESTED);
    time.timePasses(Duration.ofSeconds(10));
    assertThat(nextLog().type()).isEqualTo(EventType.REMINDER);

    approver.next().complete(Decision.approved("tester"));
    assertThat(reply.receiveMessage().outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.APPROVED);
    assertThat(nextLog().type()).isEqualTo(EventType.APPROVAL_DECIDED);

    time.timePasses(Duration.ofMinutes(5));
    log.expectNoMessage(Duration.ofMillis(100));
    assertThat(approver.reminders).containsExactly(1);
    assertThat(approver.escalations).hasValue(0);
  }

  @Test
  void lateApprovalAfterEscalationIsIgnored() {
    var approver = new ManualApprover();
    var actor = testKit.spawn(ApprovalActor.create(approver, Clock.systemUTC(), TIMING));
    TestProbe<ApprovalActor.ApprovalDecision> reply = testKit.createTestProbe();

    request(actor, reply);
    var answer = approver.next();
    assertThat(nextLog().type()).isEqualTo(EventType.APPROVAL_REQUESTED);
    for (EventType expected : List.of(EventType.REMINDER, EventType.REMINDER, EventType.ESCALATED)) {
      time.timePasses(Duration.ofSeconds(10));
      assertThat(nextLog().type()).isEqualTo(expected);
    }
    assertThat(reply.receiveMessage().outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.ESCALATED);

    answer.complete(Decision.approved("late person"));

    var late = nextLog();
    assertThat(late.type()).isEqualTo(EventType.ERROR);
    assertThat(late.payload().get("cause").toString()).contains("late decision ignored");
    log.expectNoMessage(Duration.ofMillis(100));
    reply.expectNoMessage(Duration.ofMillis(100));
  }

  @Test
  void withNoRemindersItEscalatesOnTheSingleTimer() {
    var approver = new ManualApprover();
    var actor = testKit.spawn(ApprovalActor.create(approver, Clock.systemUTC(),
        new ApprovalTiming(Duration.ofSeconds(10), 0, Duration.ofSeconds(10))));
    TestProbe<ApprovalActor.ApprovalDecision> reply = testKit.createTestProbe();

    request(actor, reply);
    assertThat(nextLog().type()).isEqualTo(EventType.APPROVAL_REQUESTED);
    time.timePasses(Duration.ofSeconds(10));
    assertThat(nextLog().type()).isEqualTo(EventType.ESCALATED);
    assertThat(reply.receiveMessage().outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.ESCALATED);
    assertThat(approver.reminders).isEmpty();
  }

  /** Every session numbers its actions from a1; one ApprovalActor keeps their requests apart. */
  @Test
  void twoSessionsWithTheSameActionIdGetTheirOwnDecisions() {
    var approver = new ManualApprover();
    var actor = testKit.spawn(ApprovalActor.create(approver, Clock.systemUTC(), TIMING));
    TestProbe<ApprovalActor.ApprovalDecision> first = testKit.createTestProbe();
    TestProbe<ApprovalActor.ApprovalDecision> second = testKit.createTestProbe();

    request(actor, first);
    request(actor, second);
    var firstAnswer = approver.next();
    var secondAnswer = approver.next();
    firstAnswer.complete(Decision.rejected("tester", "no"));
    secondAnswer.complete(Decision.approved("tester"));

    assertThat(first.receiveMessage().outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.REJECTED);
    assertThat(second.receiveMessage().outcome()).isEqualTo(ApprovalActor.ApprovalDecision.Outcome.APPROVED);
    // Neither request is left pending: no reminder or escalation follows.
    JudgeFixtures.drain(log);
    time.timePasses(Duration.ofMinutes(5));
    log.expectNoMessage(Duration.ofMillis(100));
  }
}
