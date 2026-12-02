package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.EventType;

/**
 * Holds actions that need sign-off until a human approves or rejects them (FR-16). Action types the
 * plugin doesn't list are denied. An approver error never approves, and a decision that arrives
 * after the requester cancelled is ignored (NFR-01). Reminder and escalation timers arrive in M3.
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
   * it is logged as ignored, never as APPROVED, and nobody is told (NFR-01).
   */
  public record Cancel(String actionId, String reason) implements Command {}

  private record Answered(RequestApproval request, Decision decision, Throwable error) implements Command {}

  /** What happened to one request. NO_DECISION means it was not approved (error or timeout). */
  public record ApprovalDecision(String actionId, Outcome outcome, String decidedBy, String reason, Instant at) {
    public enum Outcome {
      APPROVED,
      REJECTED,
      NO_DECISION
    }
  }

  public static final String DENIED_BY = "policy:unlisted-action-type";

  public static Behavior<Command> create(Approver approver, Clock clock) {
    return Behaviors.setup(ctx -> {
      // Actor-local: action ids we are still waiting on, mapped to their request.
      Map<String, RequestApproval> pending = new java.util.HashMap<>();
      return Behaviors.receive(Command.class)
        .onMessage(RequestApproval.class, req -> {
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
          pending.put(a.actionId(), req);
          CompletionStage<Decision> stage;
          try {
            stage = approver.decide(req.packetId(), a);
          } catch (RuntimeException e) {
            stage = CompletableFuture.failedFuture(e);
          }
          ctx.pipeToSelf(stage, (decision, err) -> new Answered(req, decision, err));
          return Behaviors.same();
        })
        .onMessage(Cancel.class, c -> {
          var req = pending.remove(c.actionId());
          if (req != null) {
            req.trajectory().log(EventType.ERROR, Map.of(
                "step", "approval", "actionId", c.actionId(), "cause", "request cancelled: " + c.reason()));
          }
          return Behaviors.same();
        })
        .onMessage(Answered.class, m -> {
          String actionId = m.request().action().actionId();
          if (pending.remove(actionId) == null) {
            Map<String, Object> ignored = new LinkedHashMap<>();
            ignored.put("step", "approval");
            ignored.put("actionId", actionId);
            ignored.put("cause", "late decision ignored: the request was already cancelled; the action is not approved");
            m.request().trajectory().log(EventType.ERROR, ignored);
            return Behaviors.same();
          }
          ApprovalDecision d;
          if (m.error() != null || m.decision() == null) {
            d = new ApprovalDecision(actionId, ApprovalDecision.Outcome.NO_DECISION, "error",
                "approver failed: " + m.error(), clock.instant());
          } else {
            var outcome = m.decision().outcome() == Decision.Outcome.APPROVED
                ? ApprovalDecision.Outcome.APPROVED : ApprovalDecision.Outcome.REJECTED;
            d = new ApprovalDecision(actionId, outcome, m.decision().decidedBy(), m.decision().reason(), clock.instant());
          }
          log(m.request(), EventType.APPROVAL_DECIDED, d);
          m.request().replyTo().tell(d);
          return Behaviors.same();
        })
        .build();
    });
  }

  private static void log(RequestApproval req, EventType type, ApprovalDecision d) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("actionId", d.actionId());
    payload.put("outcome", d.outcome().name());
    payload.put("decidedBy", d.decidedBy());
    if (d.reason() != null) {
      payload.put("reason", d.reason());
    }
    req.trajectory().log(type, payload);
  }

  private ApprovalActor() {}
}
