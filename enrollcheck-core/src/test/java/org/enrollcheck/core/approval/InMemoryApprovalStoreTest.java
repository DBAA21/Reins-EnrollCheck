package org.enrollcheck.core.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.Test;

/** Owner decision Q1: a row change and its audit event are written together, or not at all. */
class InMemoryApprovalStoreTest {

  private static final Instant T = Instant.parse("2026-12-05T10:00:00Z");
  private final InMemoryPacketData audit = new InMemoryPacketData();
  private final InMemoryApprovalStore store = new InMemoryApprovalStore(audit);
  private final OrgId org = OrgId.random();

  private PendingApproval row() {
    var a = new Action(UUID.randomUUID().toString(), "reminder_email", "holder", "d", List.of("f1"),
        ActionStatus.PROPOSED, null);
    return PendingApproval.open(org, UUID.randomUUID().toString(), "p", "fake", a, T, ApprovalTiming.DEFAULT);
  }

  private ApprovalStore.AuditEntry decided(PendingApproval r) {
    return new ApprovalStore.AuditEntry("approval", EventType.APPROVAL_DECIDED,
        Map.of("actionId", r.actionId(), "outcome", "APPROVED"), T);
  }

  @Test
  void aTransitionWritesTheRowAndItsEventTogether() {
    var r = row();
    store.insert(List.of(r));
    var next = r.decided(Decision.approved("dana").byUser("u-1"), T);
    var stored = store.transition(r, next, decided(r)).orElseThrow();

    assertThat(stored.state()).isEqualTo(PendingApproval.State.APPROVED);
    assertThat(stored.version()).isEqualTo(r.version() + 1);
    assertThat(audit.events(org, r.sessionId())).singleElement()
        .satisfies(e -> assertThat(e.eventType()).isEqualTo(EventType.APPROVAL_DECIDED));
    // A second transition from the old version is refused and writes nothing (one decision per action).
    assertThat(store.transition(r, next, decided(r))).isEmpty();
    assertThat(audit.events(org, r.sessionId())).hasSize(1);
  }

  @Test
  void whenTheEventCantBeWrittenTheRowIsUnchanged() {
    var r = row();
    store.insert(List.of(r));
    // The session belongs to another organization in the audit log, so the append fails.
    audit.appendNext(OrgId.random(), r.sessionId(), "x", EventType.SESSION_STARTED, Map.of(), T);
    assertThatThrownBy(() -> store.transition(r, r.decided(Decision.approved("dana"), T), decided(r)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(store.find(org, r.actionId())).contains(r);
  }

  @Test
  void requestsAreOrganizationScopedAndUnfinishedListsOnlyOpenWork() {
    var r = row();
    var done = row();
    store.insert(List.of(r, done));
    store.transition(done, done.decided(Decision.rejected("dana", "no"), T), null);
    assertThat(store.find(OrgId.random(), r.actionId())).isEmpty();
    assertThat(store.unfinished()).containsExactly(r);
    // A retried insert of the same rows is a no-op; another session can't claim an action id.
    store.insert(List.of(r));
    var thief = new PendingApproval(org, r.actionId(), UUID.randomUUID().toString(), "p", "fake", r.action(),
        PendingApproval.State.OPEN, T, 0, T, null, null, null, null, 0, null, 0);
    assertThatThrownBy(() -> store.insert(List.of(thief))).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void dueTimesFollowTheTiming() {
    var timing = new ApprovalTiming(java.time.Duration.ofMinutes(5), 2, java.time.Duration.ofMinutes(5));
    var r = PendingApproval.open(org, "s", "p", "fake", row().action(), T, timing);
    assertThat(r.nextDueAt()).isEqualTo(T.plusSeconds(300));
    assertThat(r.escalatesAt(timing)).isEqualTo(T.plusSeconds(900));
    var once = r.reminded(timing);
    assertThat(once.nextDueAt()).isEqualTo(T.plusSeconds(600));
    var twice = once.reminded(timing);
    assertThat(twice.nextDueAt()).isEqualTo(T.plusSeconds(900)).isEqualTo(twice.escalatesAt(timing));
  }
}
