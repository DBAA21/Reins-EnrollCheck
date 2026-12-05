package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.ManualTime;
import com.typesafe.config.ConfigFactory;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * M3's timer test in hand-off mode (FR-17, DR-11), with manual time: a stored request gets REMINDER, REMINDER, then
 * ESCALATED, and never runs; the escalation notice goes out once; a timer that falls due while a write is in flight
 * is not lost (review finding 4).
 */
class DurableApprovalTimersTest {

  private static final ActorTestKit testKit =
      ActorTestKit.create(ManualTime.config().withFallback(ConfigFactory.load()));
  private static final ManualTime time = ManualTime.get(testKit.system());

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  private final DurableFixture f = new DurableFixture();

  private void pass(Duration d) {
    f.clock.advance(d);
    time.timePasses(d);
  }

  /** Lets small steps of time pass until the condition holds (zero-delay timers, retry delays). */
  private void passUntil(java.util.function.BooleanSupplier condition) {
    DurableFixture.eventually(() -> {
      pass(Duration.ofMillis(10));
      return condition.getAsBoolean();
    });
  }

  @Test
  void silentRequestGetsTwoRemindersThenEscalatesAndNeverRuns() {
    PendingApproval r = f.open();
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);

    pass(Duration.ofSeconds(9));
    f.sync(testKit, actor);
    assertThat(f.count(r, EventType.REMINDER)).isZero();
    pass(Duration.ofSeconds(1));
    DurableFixture.eventually(() -> f.count(r, EventType.REMINDER) == 1);
    f.sync(testKit, actor);
    pass(Duration.ofSeconds(10));
    DurableFixture.eventually(() -> f.count(r, EventType.REMINDER) == 2);
    f.sync(testKit, actor);
    assertThat(f.count(r, EventType.ESCALATED)).isZero();
    pass(Duration.ofSeconds(10));
    DurableFixture.eventually(() -> f.count(r, EventType.ESCALATED) == 1);
    f.sync(testKit, actor);

    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.ESCALATED);
    assertThat(f.events(r)).filteredOn(e -> e.eventType() == EventType.REMINDER)
        .extracting(e -> e.payload().get("reminder")).containsExactly(1, 2);
    assertThat(f.listener.count("escalated")).isEqualTo(1);
    assertThat(f.listener.count("reminded")).isEqualTo(2);

    // Nothing more happens by itself: no further reminders or escalations, and it never runs.
    pass(Duration.ofMinutes(5));
    f.sync(testKit, actor);
    assertThat(f.count(r, EventType.REMINDER)).isEqualTo(2);
    assertThat(f.count(r, EventType.ESCALATED)).isEqualTo(1);
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isZero();
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isZero();
    assertThat(f.executor.calls).hasValue(0);
    assertThat(f.listener.count("escalated")).isEqualTo(1);
  }

  /** Owner decision Q2: an escalated request can't be decided by Staff; an Org admin still can. */
  @Test
  void anEscalatedRequestNeedsAnOrgAdmin() {
    PendingApproval r = f.open();
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);
    for (int i = 0; i < 3; i++) {
      pass(Duration.ofSeconds(10));
      int n = i + 1;
      DurableFixture.eventually(() -> f.count(r, EventType.REMINDER) + f.count(r, EventType.ESCALATED) == n);
      f.sync(testKit, actor);
    }
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.ESCALATED);

    assertThat(f.decide(testKit, actor, r, Decision.approved("sam").byUser("u-2"), Role.STAFF))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.NEEDS_ORG_ADMIN));
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isZero();

    assertThat(f.decide(testKit, actor, r, Decision.rejected("ada", "not needed").byUser("u-1"), Role.ORG_ADMIN))
        .isInstanceOf(ApprovalActor.Accepted.class);
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.REJECTED);
    assertThat(f.executor.calls).hasValue(0);
  }

  @Test
  void aDecisionAfterOneReminderStopsTheTimers() {
    PendingApproval r = f.open();
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);
    pass(Duration.ofSeconds(10));
    DurableFixture.eventually(() -> f.count(r, EventType.REMINDER) == 1);
    f.sync(testKit, actor);

    assertThat(f.decide(testKit, actor, r, Decision.rejected("dana", "no").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    pass(Duration.ofMinutes(5));
    f.sync(testKit, actor);
    assertThat(f.count(r, EventType.REMINDER)).isEqualTo(1);
    assertThat(f.count(r, EventType.ESCALATED)).isZero();
  }

  /**
   * Review finding 4: the reminder falls due while a decision's write is in flight; the write then fails. The
   * request is re-read and its timer re-armed from the stored due time, so the reminder still goes out.
   */
  @Test
  void aTimerDueDuringAFailingWriteIsNotLost() {
    PendingApproval r = f.open();
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);

    var hold = new CountDownLatch(1);
    f.store.holdTransitions = hold;
    f.store.failTransitions.set(1);
    var reply = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(r.orgId(), r.actionId(), Decision.approved("dana").byUser("u-1"), Role.STAFF,
        f.clock.instant().plusSeconds(60), reply.getRef()));
    DurableFixture.eventually(() -> f.store.transitionsStarted.get() == 1);

    pass(Duration.ofSeconds(10));   // the reminder's due time passes while the write is held
    f.sync(testKit, actor);
    f.store.holdTransitions = null;
    hold.countDown();
    assertThat(reply.receiveMessage(Duration.ofSeconds(5)))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.STORE_UNAVAILABLE));
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.OPEN);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isZero();

    passUntil(() -> f.count(r, EventType.REMINDER) == 1);
    assertThat(f.row(r).reminders()).isEqualTo(1);
    assertThat(f.listener.count("reminded")).isEqualTo(1);
  }
}
