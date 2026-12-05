package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.TimerScheduler;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.EventType;

/**
 * Holds actions that need sign-off until a human approves or rejects them (FR-16). Action types the
 * plugin doesn't list are denied. While a request is pending, a reminder goes out at a fixed delay;
 * after the last reminder a single timer escalates it (FR-17). Escalation, an approver error, or a
 * cancelled request never approves, and a decision that arrives afterwards is ignored (NFR-01).
 *
 * <p>One ApprovalActor serves every session, and each session numbers its actions from a1, so a
 * request is keyed by its requester and its actionId.
 */
public final class ApprovalActor {

  public sealed interface Command {}

  public record RequestApproval(
      String packetId, Action action, Set<String> typesRequiringApproval, Trajectory trajectory,
      ActorRef<ApprovalDecision> replyTo) implements Command {
    public RequestApproval {
      typesRequiringApproval = Set.copyOf(typesRequiringApproval);
    }
  }

  /**
   * The requester stopped waiting (its deadline passed). A decision that arrives later is ignored:
   * it is logged as ignored, never as APPROVED, and nobody is told (NFR-01). {@code requester} null
   * matches the action id of any requester.
   */
  public record Cancel(String actionId, String reason, ActorRef<ApprovalDecision> requester) implements Command {
    /**
     * For tests only: cancels that action id for every requester. Every session numbers its actions from
     * a1, so production callers always name the requester.
     */
    public Cancel(String actionId, String reason) {
      this(actionId, reason, null);
    }
  }

  private record Answered(RequestApproval request, Decision decision, Throwable error) implements Command {}

  private record Remind(Key key) implements Command {}

  private record Escalate(Key key) implements Command {}

  /** What happened to one request. NO_DECISION means it was not approved (error); ESCALATED: nobody decided. */
  public record ApprovalDecision(String actionId, Outcome outcome, String decidedBy, String reason, Instant at,
      String editedDraft, String decidedById) {
    public ApprovalDecision(String actionId, Outcome outcome, String decidedBy, String reason, Instant at,
        String editedDraft) {
      this(actionId, outcome, decidedBy, reason, at, editedDraft, null);
    }

    public ApprovalDecision(String actionId, Outcome outcome, String decidedBy, String reason, Instant at) {
      this(actionId, outcome, decidedBy, reason, at, null, null);
    }

    public enum Outcome {
      APPROVED,
      REJECTED,
      NO_DECISION,
      ESCALATED
    }
  }

  public static final String DENIED_BY = "policy:unlisted-action-type";
  public static final String ESCALATED_BY = "timer:escalation";

  private record Key(ActorRef<ApprovalDecision> requester, String actionId) {}

  private record Pending(RequestApproval request, int reminders) {}

  /** With the reference.conf reminder and escalation timing. */
  public static Behavior<Command> create(Approver approver, Clock clock) {
    return create(approver, clock, ApprovalTiming.DEFAULT);
  }

  public static Behavior<Command> create(Approver approver, Clock clock, ApprovalTiming timing) {
    return Behaviors.setup(ctx -> Behaviors.withTimers(timers ->
        new ApprovalActor(ctx, timers, approver, clock, timing).behavior()));
  }

  private final ActorContext<Command> ctx;
  private final TimerScheduler<Command> timers;
  private final Approver approver;
  private final Clock clock;
  private final ApprovalTiming timing;
  /** Requests we are still waiting on. Actor-local. */
  private final Map<Key, Pending> pending = new HashMap<>();

  private ApprovalActor(
      ActorContext<Command> ctx, TimerScheduler<Command> timers, Approver approver, Clock clock, ApprovalTiming timing) {
    this.ctx = ctx;
    this.timers = timers;
    this.approver = approver;
    this.clock = clock;
    this.timing = timing;
  }

  private Behavior<Command> behavior() {
    return Behaviors.receive(Command.class)
        .onMessage(RequestApproval.class, this::onRequest)
        .onMessage(Remind.class, this::onRemind)
        .onMessage(Escalate.class, this::onEscalate)
        .onMessage(Cancel.class, this::onCancel)
        .onMessage(Answered.class, this::onAnswered)
        .build();
  }

  private Behavior<Command> onRequest(RequestApproval req) {
    Action a = req.action();
    if (!req.typesRequiringApproval().contains(a.actionType())) {
      var d = new ApprovalDecision(a.actionId(), ApprovalDecision.Outcome.REJECTED, DENIED_BY,
          "action type " + a.actionType() + " is not listed by the plugin", clock.instant());
      log(req, EventType.APPROVAL_DECIDED, d);
      req.replyTo().tell(d);
      return Behaviors.same();
    }
    req.trajectory().log(EventType.APPROVAL_REQUESTED, Map.of(
        "actionId", a.actionId(), "actionType", a.actionType(), "recipientRole", a.recipientRole(),
        "findingIds", a.findingIds(), "draft", a.draft()));
    Key key = new Key(req.replyTo(), a.actionId());
    pending.put(key, new Pending(req, 0));
    if (timing.maxReminders() > 0) {
      timers.startTimerWithFixedDelay(remindKey(key), new Remind(key), timing.remindEvery());
    } else {
      timers.startSingleTimer(escalateKey(key), new Escalate(key), timing.escalateAfter());
    }
    CompletionStage<Decision> stage;
    try {
      stage = approver.decide(req.packetId(), a);
    } catch (RuntimeException e) {
      stage = CompletableFuture.failedFuture(e);
    }
    ctx.pipeToSelf(stage, (decision, err) -> new Answered(req, decision, err));
    return Behaviors.same();
  }

  private Behavior<Command> onRemind(Remind r) {
    Pending p = pending.get(r.key());
    if (p == null) {
      timers.cancel(remindKey(r.key()));
      return Behaviors.same();
    }
    int n = p.reminders() + 1;
    pending.put(r.key(), new Pending(p.request(), n));
    RequestApproval req = p.request();
    req.trajectory().log(EventType.REMINDER, Map.of(
        "actionId", req.action().actionId(), "reminder", n, "of", timing.maxReminders()));
    try {
      approver.remind(req.packetId(), req.action(), n);
    } catch (RuntimeException e) {
      ctx.getLog().warn("approver reminder failed for {}: {}", req.action().actionId(), e.toString());
    }
    if (n >= timing.maxReminders()) {
      timers.cancel(remindKey(r.key()));
      timers.startSingleTimer(escalateKey(r.key()), new Escalate(r.key()), timing.escalateAfter());
    }
    return Behaviors.same();
  }

  private Behavior<Command> onEscalate(Escalate e) {
    Pending p = pending.remove(e.key());
    cancelTimers(e.key());
    if (p == null) {
      return Behaviors.same();
    }
    RequestApproval req = p.request();
    var d = new ApprovalDecision(req.action().actionId(), ApprovalDecision.Outcome.ESCALATED, ESCALATED_BY,
        "no decision after " + p.reminders() + " reminder(s); the action is not approved", clock.instant());
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("actionId", d.actionId());
    payload.put("reminders", p.reminders());
    payload.put("decidedBy", d.decidedBy());
    payload.put("reason", d.reason());
    req.trajectory().log(EventType.ESCALATED, payload);
    try {
      approver.escalated(req.packetId(), req.action());
    } catch (RuntimeException ex) {
      ctx.getLog().warn("approver escalation notice failed for {}: {}", d.actionId(), ex.toString());
    }
    req.replyTo().tell(d);
    return Behaviors.same();
  }

  private Behavior<Command> onCancel(Cancel c) {
    var keys = pending.keySet().stream()
        .filter(k -> k.actionId().equals(c.actionId()) && (c.requester() == null || k.requester().equals(c.requester())))
        .toList();
    for (Key k : keys) {
      Pending p = pending.remove(k);
      cancelTimers(k);
      p.request().trajectory().log(EventType.ERROR, Map.of(
          "step", "approval", "actionId", c.actionId(), "cause", "request cancelled: " + c.reason()));
      approver.cancelled(p.request().packetId(), p.request().action());
    }
    return Behaviors.same();
  }

  private Behavior<Command> onAnswered(Answered m) {
    String actionId = m.request().action().actionId();
    Key key = new Key(m.request().replyTo(), actionId);
    Pending p = pending.get(key);
    if (p == null || p.request() != m.request()) {
      Map<String, Object> ignored = new LinkedHashMap<>();
      ignored.put("step", "approval");
      ignored.put("actionId", actionId);
      ignored.put("cause", "late decision ignored: the request was already cancelled or escalated; "
          + "the action is not approved");
      m.request().trajectory().log(EventType.ERROR, ignored);
      return Behaviors.same();
    }
    pending.remove(key);
    cancelTimers(key);
    ApprovalDecision d;
    if (m.error() != null || m.decision() == null) {
      d = new ApprovalDecision(actionId, ApprovalDecision.Outcome.NO_DECISION, "error",
          "approver failed: " + m.error(), clock.instant());
    } else {
      var outcome = m.decision().outcome() == Decision.Outcome.APPROVED
          ? ApprovalDecision.Outcome.APPROVED : ApprovalDecision.Outcome.REJECTED;
      // FR-19: an edit counts only with an approval; a rejected draft never runs anyway.
      String edited = outcome == ApprovalDecision.Outcome.APPROVED ? m.decision().editedDraft() : null;
      d = new ApprovalDecision(actionId, outcome, m.decision().decidedBy(), m.decision().reason(), clock.instant(),
          edited, m.decision().decidedById());
    }
    log(m.request(), EventType.APPROVAL_DECIDED, d);
    m.request().replyTo().tell(d);
    return Behaviors.same();
  }

  private void cancelTimers(Key key) {
    timers.cancel(remindKey(key));
    timers.cancel(escalateKey(key));
  }

  private static Object remindKey(Key key) {
    return java.util.List.of("remind", key);
  }

  private static Object escalateKey(Key key) {
    return java.util.List.of("escalate", key);
  }

  private static void log(RequestApproval req, EventType type, ApprovalDecision d) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("actionId", d.actionId());
    payload.put("outcome", d.outcome().name());
    payload.put("decidedBy", d.decidedBy());
    if (d.decidedById() != null) {
      payload.put("decidedById", d.decidedById());
    }
    if (d.reason() != null) {
      payload.put("reason", d.reason());
    }
    if (d.editedDraft() != null) {
      payload.put("editedDraft", d.editedDraft());
    }
    req.trajectory().log(type, payload);
  }
}
