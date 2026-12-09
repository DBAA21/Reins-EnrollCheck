package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * The durable ApprovalActor's decisions and executions (hand-off mode): FR-16 (other organization NOT_FOUND, unlisted
 * types denied), FR-18 (one outbox entry, one ACTION_EXECUTED), FR-19 (the edited draft runs), NFR-01 (TOO_LATE, a
 * failed write changes nothing, one decision per action) and the executor attempt cap (review finding 9).
 */
class DurableApprovalTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  private final DurableFixture f = new DurableFixture();

  private akka.actor.typed.ActorRef<ApprovalActor.Command> start() {
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);
    return actor;
  }

  @Test
  void approvingCreatesOneOutboxEntryAndOneExecutedEvent() {
    PendingApproval r = f.open();
    var actor = start();

    var reply = f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF);
    assertThat(reply).isInstanceOfSatisfying(ApprovalActor.Accepted.class,
        a -> assertThat(a.row().state()).isEqualTo(PendingApproval.State.APPROVED));
    // The decision is stored with its event before the reply (review finding 2).
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isEqualTo(1);

    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.data.messages(f.org)).singleElement().satisfies(m -> {
      assertThat(m.actionId()).isEqualTo(r.actionId());
      assertThat(m.body()).isEqualTo("Hello");
      assertThat(m.approvedBy()).isEqualTo("dana");
    });
    var events = f.events(r);
    var decided = events.stream().filter(e -> e.eventType() == EventType.APPROVAL_DECIDED).findFirst().orElseThrow();
    var executed = events.stream().filter(e -> e.eventType() == EventType.ACTION_EXECUTED).toList();
    assertThat(executed).singleElement().satisfies(e -> {
      assertThat(e.seq()).isGreaterThan(decided.seq());
      assertThat(e.payload()).containsEntry("actionId", r.actionId())
          .containsEntry("outboxFile", f.data.messages(f.org).get(0).reference());
    });
    assertThat(decided.payload()).containsEntry("decidedById", "u-1").containsEntry("outcome", "APPROVED");
    assertThat(f.row(r).action().status()).isEqualTo(ActionStatus.EXECUTED);
    assertThat(ApprovalAudit.violations(events)).isEmpty();
    assertThat(ApprovalAudit.unnamedDecisions(events, "u-1"::equals)).isEmpty();
    // The row turns EXECUTED in the store before the actor handles the write's result and tells the listener, so
    // wait for the callback instead of asserting it right after the row poll (flaked once in CI).
    DurableFixture.eventually(() -> f.listener.calls.contains("executed " + r.actionId()));
    f.sync(testKit, actor);
    assertThat(f.listener.calls).contains("decided " + r.actionId() + " APPROVED", "executed " + r.actionId());
    assertThat(f.listener.count("executed")).isEqualTo(1);
  }

  @Test
  void aRejectionRunsNothing() {
    PendingApproval r = f.open();
    var actor = start();
    assertThat(f.decide(testKit, actor, r, Decision.rejected("dana", "not now").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    f.sync(testKit, actor);
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.REJECTED);
    assertThat(f.executor.calls).hasValue(0);
    assertThat(f.data.messages(f.org)).isEmpty();
  }

  /** FR-19: the edited draft is logged with the approval, and it is exactly what runs. */
  @Test
  void anEditedDraftIsLoggedAndIsWhatRuns() {
    PendingApproval r = f.open("Original");
    var actor = start();
    String edited = "Hello,\n\nPlease send a copy of your ID.\n";
    assertThat(f.decide(testKit, actor, r, Decision.approvedWithEdit("dana", edited).byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.data.messages(f.org)).singleElement().satisfies(m -> assertThat(m.body()).isEqualTo(edited));
    assertThat(f.events(r)).filteredOn(e -> e.eventType() == EventType.APPROVAL_DECIDED).singleElement()
        .satisfies(e -> assertThat(e.payload()).containsEntry("editedDraft", edited));
  }

  /** FR-16, TI-05: another organization's request is NOT_FOUND, never decided. */
  @Test
  void anotherOrganizationGetsNotFound() {
    PendingApproval r = f.open();
    var actor = start();
    var reply = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(OrgId.random(), r.actionId(), Decision.approved("eve").byUser("u-9"),
        Role.ORG_ADMIN, f.clock.instant().plusSeconds(60), reply.getRef()));
    assertThat(reply.receiveMessage(Duration.ofSeconds(5)))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.NOT_FOUND));
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.OPEN);
  }

  /** Exactly one APPROVAL_DECIDED per action: a second decision is refused and logs nothing. */
  @Test
  void aSecondDecisionIsAlreadyDecided() {
    PendingApproval r = f.open();
    var actor = start();
    assertThat(f.decide(testKit, actor, r, Decision.rejected("dana", "no").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    assertThat(f.decide(testKit, actor, r, Decision.approved("sam").byUser("u-2"), Role.ORG_ADMIN))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.ALREADY_DECIDED));
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isEqualTo(1);
    assertThat(f.executor.calls).hasValue(0);
    assertThat(ApprovalAudit.violations(f.events(r))).isEmpty();
  }

  /** Owner decision Q6: a decision whose deadline passed before the write started is never applied. */
  @Test
  void aDecisionPastItsDeadlineIsTooLate() {
    PendingApproval r = f.open();
    var actor = start();
    var reply = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(r.orgId(), r.actionId(), Decision.approved("dana").byUser("u-1"), Role.STAFF,
        f.clock.instant().minusMillis(1), reply.getRef()));
    assertThat(reply.receiveMessage(Duration.ofSeconds(5)))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.TOO_LATE));
    assertThat(f.row(r)).isEqualTo(r);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isZero();
  }

  /** A decision held behind another write on the same request whose deadline passes meanwhile is TOO_LATE. */
  @Test
  void aDecisionWhoseDeadlinePassesWhileItWaitsIsTooLate() {
    PendingApproval r = f.open();
    var actor = start();
    var hold = new CountDownLatch(1);
    f.store.holdTransitions = hold;
    var first = testKit.<ApprovalActor.DecideReply>createTestProbe();
    var second = testKit.<ApprovalActor.DecideReply>createTestProbe();
    actor.tell(new ApprovalActor.Decide(r.orgId(), r.actionId(), Decision.rejected("dana", "no").byUser("u-1"),
        Role.STAFF, f.clock.instant().plusSeconds(60), first.getRef()));
    DurableFixture.eventually(() -> f.store.transitionsStarted.get() == 1);
    actor.tell(new ApprovalActor.Decide(r.orgId(), r.actionId(), Decision.approved("sam").byUser("u-2"),
        Role.STAFF, f.clock.instant().plusSeconds(1), second.getRef()));
    f.sync(testKit, actor);
    f.clock.advance(Duration.ofSeconds(2));
    f.store.holdTransitions = null;
    hold.countDown();

    assertThat(first.receiveMessage(Duration.ofSeconds(5))).isInstanceOf(ApprovalActor.Accepted.class);
    assertThat(second.receiveMessage(Duration.ofSeconds(5)))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.TOO_LATE));
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isEqualTo(1);
  }

  /** NFR-01, owner decision Q1: a failed decision write changes nothing (no row change, no event); a retry works. */
  @Test
  void aFailedDecisionWriteChangesNothing() {
    PendingApproval r = f.open();
    var actor = start();
    f.store.failTransitions.set(1);
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.STORE_UNAVAILABLE));
    assertThat(f.row(r)).isEqualTo(r);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isZero();
    assertThat(f.executor.calls).hasValue(0);

    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isEqualTo(1);
    assertThat(ApprovalAudit.violations(f.events(r))).isEmpty();
  }

  /**
   * The row changed behind the actor's back (escalated or withdrawn by another writer): the decision's write loses
   * the version check, the actor re-reads the row and decides on what it says now.
   */
  @Test
  void aDecisionOnARowThatChangedMeanwhileIsJudgedOnTheStoredRow() {
    PendingApproval r = f.open();
    var actor = start();
    f.rows.transition(r, r.escalated(), null).orElseThrow();
    assertThat(f.decide(testKit, actor, r, Decision.approved("sam").byUser("u-2"), Role.STAFF))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.NEEDS_ORG_ADMIN));
    assertThat(f.decide(testKit, actor, r, Decision.approved("ada").byUser("u-1"), Role.ORG_ADMIN))
        .isInstanceOf(ApprovalActor.Accepted.class);

    PendingApproval w = f.open();
    f.sync(testKit, actor);
    f.rows.transition(w, w.withdrawn("packet failed"), null).orElseThrow();
    assertThat(f.decide(testKit, actor, w, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.ALREADY_DECIDED));
    assertThat(f.count(w, EventType.APPROVAL_DECIDED)).isZero();
  }

  /** Owner decision Q6: when the commit's outcome is unknown, the reply never says "nothing changed". */
  @Test
  void aCommitWithAnUnknownOutcomeIsReportedAsSuch() {
    PendingApproval r = f.open();
    var actor = start();
    f.store.outcomeUnknown = true;
    f.store.failTransitions.set(1);
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.OUTCOME_UNKNOWN));
  }

  /** Review finding 9: the executor is tried executor-max-attempts times, then the request is FAILED, one ERROR. */
  @Test
  void executorFailuresAreCappedThenFailed() {
    PendingApproval r = f.open();
    f.executor.failNext.set(100);
    var actor = start();
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.FAILED);
    f.sync(testKit, actor);

    assertThat(f.executor.calls).hasValue(3);
    assertThat(f.row(r).attempts()).isEqualTo(3);
    assertThat(f.row(r).action().status()).isEqualTo(ActionStatus.APPROVED);
    assertThat(f.events(r)).filteredOn(e -> e.eventType() == EventType.ERROR).singleElement()
        .satisfies(e -> assertThat(e.payload().get("cause").toString()).contains("disk full"));
    assertThat(f.count(r, EventType.ACTION_EXECUTED)).isZero();
    assertThat(f.data.messages(f.org)).isEmpty();
    assertThat(f.listener.count("failed")).isEqualTo(1);
  }

  @Test
  void anExecutorFailureIsRetried() {
    PendingApproval r = f.open();
    f.executor.failNext.set(1);
    var actor = start();
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.executor.calls).hasValue(2);
    assertThat(f.row(r).attempts()).isEqualTo(1);
    assertThat(f.data.messages(f.org)).hasSize(1);
    assertThat(f.count(r, EventType.ERROR)).isZero();
  }

  /** FR-16: an action type the plugin doesn't list is denied by policy, as in wait mode, and never runs. */
  @Test
  void anUnlistedTypeIsDeniedAndNeverRuns() {
    f.listed = Set.of();
    PendingApproval r = f.open();
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.REJECTED);
    f.sync(testKit, actor);
    assertThat(f.events(r)).filteredOn(e -> e.eventType() == EventType.APPROVAL_DECIDED).singleElement()
        .satisfies(e -> assertThat(e.payload()).containsEntry("decidedBy", ApprovalActor.DENIED_BY)
            .containsEntry("outcome", "REJECTED"));
    assertThat(f.executor.calls).hasValue(0);
    assertThat(ApprovalAudit.unnamedDecisions(f.events(r))).isEmpty();
  }

  /** Review finding 9: the listed type is checked again before execution; a type dropped meanwhile never runs. */
  @Test
  void aTypeNoLongerListedAtExecutionNeverRuns() {
    f.listed = Set.of();
    PendingApproval r = f.approved(true);
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.FAILED);
    f.sync(testKit, actor);
    assertThat(f.executor.calls).hasValue(0);
    assertThat(f.data.messages(f.org)).isEmpty();
  }

  @Test
  void openWakesTheActorOnceForANewRequest() {
    var actor = start();
    PendingApproval r = f.open();
    actor.tell(new ApprovalActor.Open(r.orgId(), List.of(r.actionId())));
    actor.tell(new ApprovalActor.Open(r.orgId(), List.of(r.actionId())));
    DurableFixture.eventually(() -> f.listener.count("opened") >= 1);
    f.sync(testKit, actor);
    assertThat(f.listener.count("opened")).isEqualTo(1);
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
  }

  /** A lost Open: the first decision on the request loads it. */
  @Test
  void aLostOpenIsMadeUpByTheDecision() {
    var actor = start();
    PendingApproval r = f.open();
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
  }
}
