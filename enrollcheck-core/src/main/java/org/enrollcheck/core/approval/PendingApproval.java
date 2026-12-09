package org.enrollcheck.core.approval;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.store.OrgId;

/**
 * One stored approval request (DR-11): an action handed off by its session, its due time and its decision. Rows are
 * changed only through {@link ApprovalStore#transition}, which checks {@code version}.
 *
 * <p>{@code nextDueAt} is when the next timer fires: a reminder while {@code reminders < maxReminders}, otherwise
 * the escalation. {@code attempts} counts failed executor runs. {@code outboxRef} is set once EXECUTED.
 */
public record PendingApproval(
    OrgId orgId,
    String actionId,
    String sessionId,
    String packetId,
    String pluginId,
    Action action,
    State state,
    Instant createdAt,
    int reminders,
    Instant nextDueAt,
    String decidedBy,
    String decidedById,
    Instant decidedAt,
    String reason,
    int attempts,
    String outboxRef,
    long version) {

  public enum State {
    /** Waiting for a decision; reminder and escalation timers run. */
    OPEN,
    /** Nobody decided in time; never runs by itself, and only an Org admin may still decide (FR-17). */
    ESCALATED,
    /** Approved and logged; not run yet. */
    APPROVED,
    EXECUTED,
    REJECTED,
    /** Approved, but it could not run (executor attempts used up, approval missing from the audit log, type unlisted). */
    FAILED,
    /** Withdrawn without a decision (its packet failed, FR-25, or every issue it asked about was dismissed). */
    WITHDRAWN;

    /** Still owned by the ApprovalActor. */
    public boolean unfinished() {
      return this == OPEN || this == ESCALATED || this == APPROVED;
    }

    /** A decision may still be recorded. */
    public boolean decidable() {
      return this == OPEN || this == ESCALATED;
    }
  }

  public static final Set<State> UNFINISHED = EnumSet.of(State.OPEN, State.ESCALATED, State.APPROVED);

  public PendingApproval {
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(actionId, "actionId");
    Objects.requireNonNull(sessionId, "sessionId");
    Objects.requireNonNull(packetId, "packetId");
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(nextDueAt, "nextDueAt");
    if (!action.actionId().equals(actionId)) {
      throw new IllegalArgumentException("action id " + action.actionId() + " does not match " + actionId);
    }
  }

  /** A new OPEN request, its first timer one step after {@code now}. */
  public static PendingApproval open(OrgId orgId, String sessionId, String packetId, String pluginId, Action action,
      Instant now, ApprovalTiming timing) {
    Instant due = now.plus(timing.maxReminders() > 0 ? timing.remindEvery() : timing.escalateAfter());
    return new PendingApproval(orgId, action.actionId(), sessionId, packetId, pluginId,
        action.withStatus(ActionStatus.PENDING_APPROVAL, null), State.OPEN, now, 0, due, null, null, null, null, 0,
        null, 0);
  }

  /** When the request escalates if nobody answers (UI-09). */
  public Instant escalatesAt(ApprovalTiming timing) {
    if (reminders >= timing.maxReminders()) {
      return nextDueAt;
    }
    int left = timing.maxReminders() - reminders - 1;
    return nextDueAt.plus(timing.remindEvery().multipliedBy(left)).plus(timing.escalateAfter());
  }

  /** After one more reminder: the next one, or the escalation, is due one step after the current due time. */
  public PendingApproval reminded(ApprovalTiming timing) {
    int n = reminders + 1;
    Instant next = nextDueAt.plus(n < timing.maxReminders() ? timing.remindEvery() : timing.escalateAfter());
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, action, state, createdAt, n, next,
        decidedBy, decidedById, decidedAt, reason, attempts, outboxRef, version);
  }

  public PendingApproval escalated() {
    return withState(State.ESCALATED, ActionStatus.ESCALATED, action.decidedBy());
  }

  /** The decision recorded; an approval with an edited draft carries that draft (FR-19). */
  public PendingApproval decided(Decision decision, Instant at) {
    boolean approved = decision.outcome() == Decision.Outcome.APPROVED;
    Action a = action.withStatus(approved ? ActionStatus.APPROVED : ActionStatus.REJECTED, decision.decidedBy());
    if (approved && decision.editedDraft() != null) {
      a = a.withDraft(decision.editedDraft());
    }
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, a,
        approved ? State.APPROVED : State.REJECTED, createdAt, reminders, nextDueAt, decision.decidedBy(),
        decision.decidedById(), at, decision.reason(), attempts, outboxRef, version);
  }

  /** Rejected by policy, not by a person (an action type the plugin doesn't list). */
  public PendingApproval denied(String by, String why, Instant at) {
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId,
        action.withStatus(ActionStatus.REJECTED, by), State.REJECTED, createdAt, reminders, nextDueAt, by, null, at,
        why, attempts, outboxRef, version);
  }

  public PendingApproval failedAttempt() {
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, action, state, createdAt, reminders,
        nextDueAt, decidedBy, decidedById, decidedAt, reason, attempts + 1, outboxRef, version);
  }

  public PendingApproval executed(String ref) {
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, action.executed(ref), State.EXECUTED,
        createdAt, reminders, nextDueAt, decidedBy, decidedById, decidedAt, reason, attempts, ref, version);
  }

  /** It will never run; the action keeps its last status (APPROVED stays APPROVED, FR-18). */
  public PendingApproval failed(String why) {
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, action, State.FAILED, createdAt,
        reminders, nextDueAt, decidedBy, decidedById, decidedAt, why, attempts, outboxRef, version);
  }

  /**
   * A request still waiting for a decision, with its action replaced by {@code next} (fewer issues, rebuilt draft):
   * state, request time, reminders and due time stay as they are.
   */
  public PendingApproval revised(Action next) {
    if (!next.actionId().equals(actionId)) {
      throw new IllegalArgumentException("action id " + next.actionId() + " does not match " + actionId);
    }
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, next, state, createdAt, reminders,
        nextDueAt, decidedBy, decidedById, decidedAt, reason, attempts, outboxRef, version);
  }

  public PendingApproval withdrawn(String why) {
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, action, State.WITHDRAWN, createdAt,
        reminders, nextDueAt, decidedBy, decidedById, decidedAt, why, attempts, outboxRef, version);
  }

  private PendingApproval withState(State s, ActionStatus status, String by) {
    return new PendingApproval(orgId, actionId, sessionId, packetId, pluginId, action.withStatus(status, by), s,
        createdAt, reminders, nextDueAt, decidedBy, decidedById, decidedAt, reason, attempts, outboxRef, version);
  }
}
