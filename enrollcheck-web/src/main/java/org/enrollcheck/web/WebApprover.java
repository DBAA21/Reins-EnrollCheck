package org.enrollcheck.web;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.springframework.stereotype.Component;

/**
 * The web approver (FR-16, UI-08): each action waiting for sign-off sits here until a signed-in person decides in
 * the browser. It implements the core's Approver interface, so the core needs no change for it. Reminders and
 * escalation are the core ApprovalActor's timers (FR-17); this class only records them for the Approvals screen
 * (UI-09). A timeout never approves: an escalated request can no longer be decided here.
 */
@Component
public class WebApprover implements Approver {

  /** One waiting request. {@code key} is the web's action id: packet id and action id together. */
  public record Waiting(String key, String packetId, Action action, Instant requestedAt, int reminders,
      boolean escalated, CompletableFuture<Decision> answer) {

    Waiting withReminders(int n) {
      return new Waiting(key, packetId, action, requestedAt, n, escalated, answer);
    }

    Waiting asEscalated() {
      return new Waiting(key, packetId, action, requestedAt, reminders, true, answer);
    }
  }

  /** Why a decision from the browser could not be applied. */
  public enum Refusal {
    UNKNOWN,
    ALREADY_DECIDED,
    ESCALATED
  }

  private final Map<String, Waiting> waiting = new ConcurrentHashMap<>();
  private final Clock clock;

  public WebApprover() {
    this(Clock.systemUTC());
  }

  WebApprover(Clock clock) {
    this.clock = clock;
  }

  /** The web's id for an action: action ids repeat across packets (every first action is a1). */
  public static String key(String packetId, String actionId) {
    return packetId + "~" + actionId;
  }

  @Override
  public CompletionStage<Decision> decide(String packetId, Action action) {
    var answer = new CompletableFuture<Decision>();
    String key = key(packetId, action.actionId());
    waiting.put(key, new Waiting(key, packetId, action, clock.instant(), 0, false, answer));
    // The request leaves the queue once answered, whoever answered it.
    answer.whenComplete((d, e) -> waiting.remove(key));
    return answer;
  }

  @Override
  public void remind(String packetId, Action action, int n) {
    waiting.computeIfPresent(key(packetId, action.actionId()), (k, w) -> w.withReminders(n));
  }

  @Override
  public void escalated(String packetId, Action action) {
    String key = key(packetId, action.actionId());
    Waiting w = waiting.computeIfPresent(key, (k, old) -> old.asEscalated());
    if (w != null) {
      // The ApprovalActor has already recorded ESCALATED; nothing will read this answer. Leave the queue.
      waiting.remove(key);
    }
  }

  /** Everything still waiting, oldest first. */
  public List<Waiting> waiting() {
    return waiting.values().stream().sorted(Comparator.comparing(Waiting::requestedAt)).toList();
  }

  public Optional<Waiting> find(String key) {
    return Optional.ofNullable(waiting.get(key));
  }

  /**
   * A signed-in person's decision. Returns empty when it was applied, or why not: the request is unknown, was
   * already decided, or escalated (and a timeout never turns into an approval).
   */
  public Optional<Refusal> answer(String key, Decision decision) {
    Waiting w = waiting.get(key);
    if (w == null) {
      return Optional.of(Refusal.UNKNOWN);
    }
    if (w.escalated()) {
      return Optional.of(Refusal.ESCALATED);
    }
    return w.answer().complete(decision) ? Optional.empty() : Optional.of(Refusal.ALREADY_DECIDED);
  }
}
