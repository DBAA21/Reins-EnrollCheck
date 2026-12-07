package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * DR-11: after a restart the durable ApprovalActor reloads every unfinished request from the store and re-arms its
 * timers from the stored due times. Each crash point between "approved" and "executed" is pre-seeded and ends with
 * exactly one outbox entry and one ACTION_EXECUTED event (review findings 2 and 3).
 */
class ApprovalReloadTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  private final DurableFixture f = new DurableFixture();

  @Test
  void theReminderStillFiresAfterARestart() {
    PendingApproval r = f.open();
    var first = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, first);
    testKit.stop(first);

    // The node was down for most of the delay; the new incarnation fires at the stored due time, not 10s later.
    f.clock.advance(Duration.ofMillis(9_700));
    var second = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, second);
    assertThat(f.count(r, EventType.REMINDER)).isZero();
    f.clock.advance(Duration.ofMillis(300));
    DurableFixture.eventually(() -> f.count(r, EventType.REMINDER) == 1);
    assertThat(f.row(r).reminders()).isEqualTo(1);
    assertThat(f.row(r).nextDueAt()).isEqualTo(r.nextDueAt().plus(DurableFixture.TIMING.remindEvery()));
  }

  @Test
  void overdueTimersFireAtOnceInOrder() {
    PendingApproval r = f.open();
    f.clock.advance(Duration.ofSeconds(25));   // past reminder 1 (10s) and reminder 2 (20s), before escalation (30s)
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    DurableFixture.eventually(() -> f.count(r, EventType.REMINDER) == 2);
    f.sync(testKit, actor);
    assertThat(f.count(r, EventType.ESCALATED)).isZero();
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.OPEN);
  }

  @Test
  void anEscalatedRequestIsStillDecidableAfterReloadAndItsNoticeIsResent() {
    PendingApproval r = f.open();
    f.rows.put(r.escalated());
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);
    assertThat(f.listener.count("escalated")).isEqualTo(1);

    assertThat(f.decide(testKit, actor, r, Decision.approved("sam").byUser("u-2"), Role.STAFF))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.NEEDS_ORG_ADMIN));
    assertThat(f.decide(testKit, actor, r, Decision.approved("ada").byUser("u-1"), Role.ORG_ADMIN))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.data.messages(f.org)).hasSize(1);
  }

  @Test
  void anApprovedRequestThatNeverRanRunsOnceAfterReload() {
    PendingApproval r = f.approved(true);
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    f.sync(testKit, actor);

    assertThat(f.executor.calls).hasValue(1);
    assertThat(f.data.messages(f.org)).singleElement().satisfies(m -> assertThat(m.actionId()).isEqualTo(r.actionId()));
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isEqualTo(1);
    assertThat(f.row(r).outboxRef()).isEqualTo(f.data.messages(f.org).get(0).reference());
    assertThat(ApprovalAudit.violations(f.events(r))).isEmpty();
  }

  /** Crash after the outbox entry was added, before ACTION_EXECUTED: no second entry, one ACTION_EXECUTED. */
  @Test
  void crashAfterTheOutboxEntryLogsTheExecutionOnceWithoutASecondEntry() throws Exception {
    PendingApproval r = f.approved(true);
    String ref = f.executor.delegate.execute(r.orgId(), r.sessionId(), r.packetId(), r.action());
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    f.sync(testKit, actor);

    assertThat(f.data.messages(f.org)).hasSize(1);
    assertThat(f.row(r).outboxRef()).isEqualTo(ref);
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isEqualTo(1);
    assertThat(f.events(r)).filteredOn(e -> e.eventType() == EventType.ACTION_EXECUTED)
        .singleElement().satisfies(e -> assertThat(e.payload()).containsEntry("outboxFile", ref));
    assertThat(ApprovalAudit.violations(f.events(r))).isEmpty();
  }

  /** Crash after ACTION_EXECUTED was logged, before the row said EXECUTED: the row is closed, nothing is repeated. */
  @Test
  void crashAfterTheExecutionWasLoggedOnlyClosesTheRow() throws Exception {
    PendingApproval r = f.approved(true);
    String ref = f.executor.delegate.execute(r.orgId(), r.sessionId(), r.packetId(), r.action());
    f.data.appendNext(r.orgId(), r.sessionId(), "executor", EventType.ACTION_EXECUTED,
        Map.of("actionId", r.actionId(), "outboxFile", ref), f.clock.instant());
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    f.sync(testKit, actor);

    assertThat(f.data.messages(f.org)).hasSize(1);
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isEqualTo(1);
    assertThat(f.row(r).outboxRef()).isEqualTo(ref);
    assertThat(ApprovalAudit.violations(f.events(r))).isEmpty();
  }

  /** Review finding 2: an APPROVED row whose APPROVAL_DECIDED event is not in the audit log never runs. */
  @Test
  void anApprovedRowWithoutItsLoggedDecisionIsNotExecuted() {
    PendingApproval r = f.approved(false);
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.FAILED);
    f.sync(testKit, actor);

    assertThat(f.executor.calls).hasValue(0);
    assertThat(f.data.messages(f.org)).isEmpty();
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isZero();
    assertThat(f.events(r)).filteredOn(e -> e.eventType() == EventType.ERROR).singleElement()
        .satisfies(e -> assertThat(e.payload().get("cause").toString()).contains("not in the audit log"));
    assertThat(f.listener.count("failed")).isEqualTo(1);
  }

  @Test
  void decisionsWaitForTheReload() {
    PendingApproval r = f.open();
    var hold = new CountDownLatch(1);
    f.store.holdUnfinished = hold;
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    var reply = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(r.orgId(), r.actionId(), Decision.approved("dana").byUser("u-1"), Role.STAFF,
        f.clock.instant().plusSeconds(60), reply.getRef()));
    reply.expectNoMessage(Duration.ofMillis(300));

    hold.countDown();
    assertThat(reply.receiveMessage(Duration.ofSeconds(5))).isInstanceOf(ApprovalActor.Accepted.class);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isEqualTo(1);
  }

  /** Review finding 5: a failed load is retried inside the actor (no supervisor here). */
  @Test
  void aFailedLoadIsRetriedInTheActor() {
    PendingApproval r = f.open();
    f.store.failUnfinished.set(2);
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    assertThat(f.store.unfinishedCalls).hasValue(3);
  }

  /** TI-05: after a reload, another organization can't see or decide a request, even with its action id. */
  @Test
  void anotherOrganizationCantDecideAReloadedRequest() {
    PendingApproval r = f.open();
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    var reply = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(OrgId.random(), r.actionId(), Decision.approved("eve").byUser("u-9"),
        Role.ORG_ADMIN, f.clock.instant().plusSeconds(60), reply.getRef()));
    assertThat(reply.receiveMessage(Duration.ofSeconds(5)))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.NOT_FOUND));
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.OPEN);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isZero();
  }
}
