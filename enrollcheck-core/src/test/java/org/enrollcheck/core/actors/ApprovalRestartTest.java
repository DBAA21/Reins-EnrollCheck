package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * Review finding 5: the durable ApprovalActor, as ReviewSystem starts it, is restarted after a failure in {@code
 * running}; the new incarnation reloads from the store, and completions the old one started are ignored.
 */
class ApprovalRestartTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  private final DurableFixture f = new DurableFixture();

  @Test
  void aThrowInRunningRestartsTheActorWhichReloadsAndCarriesOn() {
    PendingApproval r = f.open();
    var actor = testKit.spawn(ApprovalActor.supervisedDurable(f.deps()));
    f.sync(testKit, actor);
    assertThat(f.store.unfinishedCalls).hasValue(1);

    f.clock.crashNext();   // the next message the actor handles throws
    var lost = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(r.orgId(), r.actionId(), Decision.approved("dana").byUser("u-1"), Role.STAFF,
        f.clock.peek().plusSeconds(60), lost.getRef()));
    DurableFixture.eventually(() -> f.store.unfinishedCalls.get() == 2);

    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.executor.calls).hasValue(1);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isEqualTo(1);
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isEqualTo(1);
  }

  /**
   * An execution of the old incarnation finishes (with an error) after the restart, while the new incarnation is
   * running the same action. Its completion must not count as the new run's failure.
   */
  @Test
  void aStaleCompletionFromBeforeTheRestartIsIgnored() throws Exception {
    PendingApproval r = f.approved(true);
    var oldRun = new CountDownLatch(1);
    var newRun = new CountDownLatch(1);
    f.executor.holds.put(1, oldRun);
    f.executor.failingHolds.add(1);
    f.executor.holds.put(2, newRun);
    var actor = testKit.spawn(ApprovalActor.supervisedDurable(f.deps()));
    DurableFixture.eventually(() -> f.executor.calls.get() == 1);   // the first run is in the executor, held

    f.clock.crashNext();   // the next message the actor handles throws; it is lost with the old incarnation
    var lost = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(r.orgId(), "other", Decision.approved("x"), Role.STAFF,
        f.clock.peek().plusSeconds(60), lost.getRef()));
    DurableFixture.eventually(() -> f.store.unfinishedCalls.get() == 2);
    DurableFixture.eventually(() -> f.executor.calls.get() == 2);   // the new incarnation's run, held too

    oldRun.countDown();   // the old run fails now, while the new one is in flight
    Thread.sleep(300);
    newRun.countDown();
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    f.sync(testKit, actor);

    assertThat(f.executor.calls).hasValue(2);
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.EXECUTED);
    assertThat(f.row(r).attempts()).isZero();
    assertThat(f.count(r, EventType.ERROR)).isZero();
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isEqualTo(1);
    assertThat(f.data.messages(f.org)).hasSize(1);
    assertThat(ApprovalAudit.violations(f.events(r))).isEmpty();
  }
}
