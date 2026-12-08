package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.TimerScheduler;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.approval.ApprovalStore;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;

/**
 * Holds actions that need sign-off until a human approves or rejects them (FR-16). Action types the
 * plugin doesn't list are denied. While a request is pending, a reminder goes out at a fixed delay;
 * after the last reminder a single timer escalates it (FR-17). Escalation, an approver error, or a
 * cancelled request never approves, and a decision that arrives afterwards is ignored (NFR-01).
 *
 * <p>One ApprovalActor serves every session, and each session numbers its actions from a1, so a
 * request is keyed by its requester and its actionId.
 *
 * <p>Two modes. Attached ({@link #create}, wait mode: CLI and eval): a waiting session asks with {@link
 * RequestApproval} and the {@link Approver} answers. Durable ({@link #durable}, hand-off mode: the web app, DR-11):
 * the session stores the requests and ends; this actor, a cluster singleton, then owns them. It reloads every
 * unfinished request at start and re-arms its timers from the stored due times; {@link Decide} records a decision;
 * an approved action runs here, once its APPROVED decision is confirmed in the audit log. Every row change is stored
 * with its audit event in one atomic store operation ({@link ApprovalStore#transition}).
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

  // ---- hand-off (durable) protocol, DR-11 -------------------------------------------------------------------

  /**
   * Wake-up: the session has stored these requests (hand-off mode). The actor loads each one it doesn't hold yet and
   * arms its timers. Idempotent; a lost Open is made up for at the next reload or by the first Decide on the request.
   */
  public record Open(OrgId orgId, List<String> actionIds) implements Command {
    public Open {
      java.util.Objects.requireNonNull(orgId, "orgId");
      actionIds = List.copyOf(actionIds);
    }
  }

  /**
   * A signed-in user's decision on a stored request of their organization. {@code deadline}: when the caller stops
   * waiting; a decision whose deadline passed before the actor started writing it is never applied ({@link
   * Refusal#TOO_LATE}). The reply comes only after the row and its APPROVAL_DECIDED event are stored together.
   */
  public record Decide(OrgId orgId, String actionId, Decision decision, Role role, Instant deadline,
      ActorRef<DecideReply> replyTo) implements Command {
    public Decide {
      java.util.Objects.requireNonNull(orgId, "orgId");
      java.util.Objects.requireNonNull(actionId, "actionId");
      java.util.Objects.requireNonNull(decision, "decision");
      java.util.Objects.requireNonNull(role, "role");
      java.util.Objects.requireNonNull(deadline, "deadline");
      java.util.Objects.requireNonNull(replyTo, "replyTo");
    }
  }

  /**
   * DR-16 (durable mode): the organization is being deleted. Every request of it this actor holds is dropped with its
   * timers (a run in flight is told to stop), and from now on its Open and Decide messages are ignored or refused
   * NOT_FOUND. Answered once done. After a restart the reload skips the organization (the store's unfinished()).
   */
  public record ForgetOrganization(OrgId orgId, ActorRef<akka.Done> replyTo) implements Command {
    public ForgetOrganization {
      java.util.Objects.requireNonNull(orgId, "orgId");
      java.util.Objects.requireNonNull(replyTo, "replyTo");
    }
  }

  public sealed interface DecideReply {}

  /** Stored, with its APPROVAL_DECIDED event. An approved action runs afterwards. */
  public record Accepted(PendingApproval row) implements DecideReply {}

  public record Refused(Refusal reason) implements DecideReply {}

  public enum Refusal {
    /** No such request in the caller's organization (another organization's is NOT_FOUND too, TI-05). */
    NOT_FOUND,
    /** Already decided, escalated-and-decided, executed, failed or withdrawn. */
    ALREADY_DECIDED,
    /** The request is ESCALATED; only an Org admin may still decide it. */
    NEEDS_ORG_ADMIN,
    /** The actor is still reloading and can't hold more requests; try again. */
    NOT_READY,
    /** The store failed; the write was rolled back, so nothing changed. */
    STORE_UNAVAILABLE,
    /** The store lost its connection while committing: the decision may or may not be saved. */
    OUTCOME_UNKNOWN,
    /** The caller's deadline passed before the write started; the decision was not applied. */
    TOO_LATE
  }

  private record Reload(UUID incarnation) implements Command {}

  private record Loaded(UUID incarnation, List<PendingApproval> rows, Throwable error) implements Command {}

  /** A lookup for an Open ({@code decide} null) or for a Decide on a request this actor didn't hold. */
  private record Found(UUID incarnation, RowKey key, Optional<PendingApproval> row, Throwable error, Decide decide)
      implements Command {}

  private record Due(UUID incarnation, RowKey key) implements Command {}

  private record Written(UUID incarnation, RowKey key, long op, Optional<PendingApproval> row, Throwable error)
      implements Command {}

  private record Refresh(UUID incarnation, RowKey key, long op) implements Command {}

  private record Refreshed(UUID incarnation, RowKey key, long op, Optional<PendingApproval> row, Throwable error)
      implements Command {}

  private record AuditRead(UUID incarnation, RowKey key, long op, boolean approved, boolean executedLogged,
      Throwable error) implements Command {}

  private record Ran(UUID incarnation, RowKey key, long op, String ref, Throwable error) implements Command {}

  private record RunTimedOut(UUID incarnation, RowKey key, long op) implements Command {}

  private record RetryRun(UUID incarnation, RowKey key) implements Command {}

  private record RowKey(OrgId orgId, String actionId) {}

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
        // Wait mode keeps nothing per organization beyond a waiting session, which the supervisor stops (DR-16).
        .onMessage(ForgetOrganization.class, m -> {
          m.replyTo().tell(akka.Done.getInstance());
          return Behaviors.same();
        })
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
    return List.of("remind", key);
  }

  private static Object escalateKey(Key key) {
    return List.of("escalate", key);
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

  // ---- durable (hand-off) implementation --------------------------------------------------------------------

  /** At most this many Decide and Open messages wait while the actor reloads; more are refused NOT_READY. */
  static final int STASH_CAPACITY = 1000;

  /** The durable ApprovalActor (hand-off mode). Start it supervised: {@link #supervisedDurable}. */
  public static Behavior<Command> durable(ApprovalDeps deps) {
    return Behaviors.setup(ctx -> Behaviors.withTimers(timers -> Behaviors.withStash(STASH_CAPACITY,
        stash -> new Durable(ctx, timers, stash, deps).start())));
  }

  /**
   * Restarted with backoff after any failure (review finding 5): a restart reloads every unfinished request from the
   * store, and completions the previous incarnation started are ignored.
   */
  public static Behavior<Command> supervisedDurable(ApprovalDeps deps) {
    java.time.Duration min = deps.retryDelay().compareTo(java.time.Duration.ofSeconds(1)) < 0
        ? deps.retryDelay() : java.time.Duration.ofSeconds(1);
    return Behaviors.supervise(durable(deps))
        .onFailure(Exception.class, akka.actor.typed.SupervisorStrategy.restartWithBackoff(min,
            java.time.Duration.ofSeconds(30), 0.2));
  }

  static final String ACTOR = "approval";
  static final String EXECUTOR = "executor";

  private static final class Durable {

    private enum Kind { REMIND, ESCALATE, DECISION, DENY, ATTEMPT, EXECUTED, FAILED }

    /** One request this actor holds, and what it is doing with it (at most one store or executor call at a time). */
    private static final class Slot {
      PendingApproval row;
      /** The correlation id of the call in flight; 0 when none (review finding 4: the write-in-flight marker). */
      long op;
      Kind kind;
      Decide decide;
      /** Decisions that arrived while a call was in flight; handled in order once it is done. */
      final Deque<Decide> deferred = new ArrayDeque<>();
      /** An execution attempt or audit read failed; the next one waits for the retry delay. */
      boolean waitingRetry;
      /** The audit log already has ACTION_EXECUTED for this action (seen before the run). */
      boolean executedLogged;
      java.util.concurrent.atomic.AtomicBoolean cancelRun;

      Slot(PendingApproval row) {
        this.row = row;
      }

      boolean busy() {
        return op != 0;
      }
    }

    private final ActorContext<Command> ctx;
    private final TimerScheduler<Command> timers;
    private final akka.actor.typed.javadsl.StashBuffer<Command> stash;
    private final ApprovalDeps deps;
    private final ApprovalTiming timing;
    private final java.util.concurrent.Executor blocking;
    /** New for every start and restart; completions carrying another one belong to an earlier incarnation. */
    private final UUID incarnation = UUID.randomUUID();
    private final Map<RowKey, Slot> slots = new HashMap<>();
    /** DR-16: organizations being deleted; nothing of theirs is held or loaded again. */
    private final java.util.Set<OrgId> forgotten = new java.util.HashSet<>();
    private long ops;

    Durable(ActorContext<Command> ctx, TimerScheduler<Command> timers,
        akka.actor.typed.javadsl.StashBuffer<Command> stash, ApprovalDeps deps) {
      this.ctx = ctx;
      this.timers = timers;
      this.stash = stash;
      this.deps = deps;
      this.timing = deps.timing();
      this.blocking = ctx.getSystem().dispatchers().lookup(
          akka.actor.typed.DispatcherSelector.fromConfig(org.enrollcheck.core.config.EnrollCheckSettings.BLOCKING_DISPATCHER));
    }

    // ---- loading

    Behavior<Command> start() {
      load();
      return loading();
    }

    private void load() {
      ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> deps.store().unfinished(), blocking),
          (rows, err) -> new Loaded(incarnation, rows, err));
    }

    private Behavior<Command> loading() {
      return Behaviors.receive(Command.class)
          .onMessage(Loaded.class, m -> m.incarnation().equals(incarnation), this::onLoaded)
          .onMessage(Reload.class, m -> m.incarnation().equals(incarnation), m -> {
            load();
            return Behaviors.same();
          })
          .onMessage(Decide.class, m -> {
            if (stash.isFull()) {
              m.replyTo().tell(new Refused(Refusal.NOT_READY));
            } else {
              stash.stash(m);
            }
            return Behaviors.same();
          })
          .onMessage(Open.class, m -> {
            if (!stash.isFull()) {
              stash.stash(m);
            }
            return Behaviors.same();
          })
          .onMessage(ForgetOrganization.class, m -> {
            // Remembered at once, so the reload's rows of the organization are dropped when they arrive.
            forgotten.add(m.orgId());
            m.replyTo().tell(akka.Done.getInstance());
            return Behaviors.same();
          })
          .onAnyMessage(this::ignored)
          .build();
    }

    private Behavior<Command> onLoaded(Loaded m) {
      if (m.error() != null) {
        // Review finding 5: a failed load is tried again here, not by crashing the actor.
        ctx.getLog().warn("could not load the approval requests, trying again in {}: {}", deps.retryDelay(),
            m.error().getClass().getSimpleName());
        timers.startSingleTimer("reload", new Reload(incarnation), deps.retryDelay());
        return Behaviors.same();
      }
      for (PendingApproval row : m.rows()) {
        if (forgotten.contains(row.orgId())) {
          continue;
        }
        Slot slot = new Slot(row);
        slots.put(key(row), slot);
        if (row.state() == PendingApproval.State.ESCALATED) {
          // Review finding 10: a notice lost in the restart is sent again (the listener is idempotent).
          tellListener(l -> l.escalated(row));
        }
      }
      ctx.getLog().info("reloaded {} unfinished approval request(s)", slots.size());
      for (Slot slot : List.copyOf(slots.values())) {
        settle(slot);
      }
      return stash.unstashAll(running());
    }

    // ---- running

    private Behavior<Command> running() {
      return Behaviors.receive(Command.class)
          .onMessage(Open.class, this::onOpen)
          .onMessage(Decide.class, this::onDecide)
          .onMessage(ForgetOrganization.class, this::onForget)
          .onMessage(Found.class, m -> current(m.incarnation()), this::onFound)
          .onMessage(Due.class, m -> current(m.incarnation()), this::onDue)
          .onMessage(Written.class, m -> current(m.incarnation()), this::onWritten)
          .onMessage(Refresh.class, m -> current(m.incarnation()), this::onRefresh)
          .onMessage(Refreshed.class, m -> current(m.incarnation()), this::onRefreshed)
          .onMessage(AuditRead.class, m -> current(m.incarnation()), this::onAuditRead)
          .onMessage(Ran.class, m -> current(m.incarnation()), this::onRan)
          .onMessage(RunTimedOut.class, m -> current(m.incarnation()), this::onRunTimedOut)
          .onMessage(RetryRun.class, m -> current(m.incarnation()), this::onRetryRun)
          .onAnyMessage(this::ignored)
          .build();
    }

    private boolean current(UUID inc) {
      return incarnation.equals(inc);
    }

    private Behavior<Command> ignored(Command m) {
      if (m instanceof RequestApproval r) {
        // Wait-mode requests go to the attached actor; this one never answers them.
        ctx.getLog().warn("the durable approval actor got a wait-mode request for {}; ignored", r.action().actionId());
      }
      // Anything else is a completion or timer of an earlier incarnation (review finding 5): ignored.
      return Behaviors.same();
    }

    private Behavior<Command> onForget(ForgetOrganization m) {
      forgotten.add(m.orgId());
      for (Slot slot : List.copyOf(slots.values())) {
        if (!slot.row.orgId().equals(m.orgId())) {
          continue;
        }
        RowKey key = key(slot.row);
        if (slot.cancelRun != null) {
          slot.cancelRun.set(true);
        }
        timers.cancel(List.of("refresh", key));
        timers.cancel(List.of("run", key));
        timers.cancel(List.of("retry", key));
        timers.cancel(List.of("open", key));
        // Completions still in flight find no slot and are ignored.
        drop(slot, Refusal.NOT_FOUND);
      }
      m.replyTo().tell(akka.Done.getInstance());
      return Behaviors.same();
    }

    private Behavior<Command> onOpen(Open m) {
      if (forgotten.contains(m.orgId())) {
        return Behaviors.same();
      }
      for (String id : m.actionIds()) {
        RowKey key = new RowKey(m.orgId(), id);
        if (!slots.containsKey(key)) {
          lookup(key, null);
        }
      }
      return Behaviors.same();
    }

    private void lookup(RowKey key, Decide decide) {
      ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> deps.store().find(key.orgId(), key.actionId()), blocking),
          (row, err) -> new Found(incarnation, key, row, err, decide));
    }

    private Behavior<Command> onFound(Found m) {
      Decide d = m.decide();
      if (forgotten.contains(m.key().orgId())) {
        if (d != null) {
          d.replyTo().tell(new Refused(Refusal.NOT_FOUND));
        }
        return Behaviors.same();
      }
      Slot slot = slots.get(m.key());
      if (slot == null && m.error() == null && m.row().isPresent() && m.row().get().state().unfinished()) {
        slot = new Slot(m.row().get());
        slots.put(m.key(), slot);
        PendingApproval row = slot.row;
        if (d == null) {
          tellListener(l -> l.opened(row));
        }
        if (d != null) {
          decideOn(slot, d);
        }
        settle(slot);
        return Behaviors.same();
      }
      if (slot != null) {
        // Loaded meanwhile (another lookup, an Open): handle the decision as any other.
        if (d != null) {
          return onDecide(d);
        }
        return Behaviors.same();
      }
      if (d == null) {
        if (m.error() != null) {
          ctx.getLog().warn("could not load approval request {}, trying again in {}", m.key().actionId(),
              deps.retryDelay());
          timers.startSingleTimer(List.of("open", m.key()), new Open(m.key().orgId(), List.of(m.key().actionId())),
              deps.retryDelay());
        }
        return Behaviors.same();
      }
      if (m.error() != null) {
        d.replyTo().tell(new Refused(Refusal.STORE_UNAVAILABLE));
      } else if (m.row().isEmpty()) {
        d.replyTo().tell(new Refused(Refusal.NOT_FOUND));
      } else {
        d.replyTo().tell(new Refused(Refusal.ALREADY_DECIDED));
      }
      return Behaviors.same();
    }

    private Behavior<Command> onDecide(Decide d) {
      if (forgotten.contains(d.orgId())) {
        d.replyTo().tell(new Refused(Refusal.NOT_FOUND));
        return Behaviors.same();
      }
      if (deps.clock().instant().isAfter(d.deadline())) {
        d.replyTo().tell(new Refused(Refusal.TOO_LATE));
        return Behaviors.same();
      }
      RowKey key = new RowKey(d.orgId(), d.actionId());
      Slot slot = slots.get(key);
      if (slot == null) {
        lookup(key, d);
        return Behaviors.same();
      }
      decideOn(slot, d);
      settle(slot);
      return Behaviors.same();
    }

    /** Applies a decision to a held request, or defers it while a call on that request is in flight. */
    private void decideOn(Slot slot, Decide d) {
      if (slot.busy()) {
        slot.deferred.add(d);
        return;
      }
      Instant now = deps.clock().instant();
      if (now.isAfter(d.deadline())) {
        // Owner decision (review Q6): the deadline passed before the write started; never applied.
        d.replyTo().tell(new Refused(Refusal.TOO_LATE));
        return;
      }
      PendingApproval row = slot.row;
      if (!row.state().decidable()) {
        d.replyTo().tell(new Refused(Refusal.ALREADY_DECIDED));
        return;
      }
      if (row.state() == PendingApproval.State.ESCALATED && d.role() != Role.ORG_ADMIN) {
        d.replyTo().tell(new Refused(Refusal.NEEDS_ORG_ADMIN));
        return;
      }
      PendingApproval next = row.decided(d.decision(), now);
      Map<String, Object> payload = decisionPayload(next, d.decision().outcome().name(), d.decision().editedDraft());
      write(slot, next, new ApprovalStore.AuditEntry(ACTOR, EventType.APPROVAL_DECIDED, payload, now), Kind.DECISION,
          d);
    }

    private static Map<String, Object> decisionPayload(PendingApproval row, String outcome, String editedDraft) {
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("actionId", row.actionId());
      payload.put("outcome", outcome);
      payload.put("decidedBy", row.decidedBy());
      if (row.decidedById() != null) {
        payload.put("decidedById", row.decidedById());
      }
      if (row.reason() != null) {
        payload.put("reason", row.reason());
      }
      // FR-19: an edit counts only with an approval.
      if (editedDraft != null && "APPROVED".equals(outcome)) {
        payload.put("editedDraft", editedDraft);
      }
      return payload;
    }

    private Behavior<Command> onDue(Due m) {
      Slot slot = slots.get(m.key());
      if (slot == null || slot.busy() || slot.row.state() != PendingApproval.State.OPEN) {
        // A call is in flight: the timer is re-armed from the stored due time once it is done (review finding 4).
        return Behaviors.same();
      }
      Instant now = deps.clock().instant();
      PendingApproval row = slot.row;
      if (now.isBefore(row.nextDueAt())) {
        arm(slot);
        return Behaviors.same();
      }
      if (row.reminders() < timing.maxReminders()) {
        PendingApproval next = row.reminded(timing);
        write(slot, next, new ApprovalStore.AuditEntry(ACTOR, EventType.REMINDER, Map.of(
            "actionId", row.actionId(), "reminder", next.reminders(), "of", timing.maxReminders()), now),
            Kind.REMIND, null);
      } else {
        PendingApproval next = row.escalated();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actionId", row.actionId());
        payload.put("reminders", row.reminders());
        payload.put("decidedBy", ESCALATED_BY);
        payload.put("reason", "no decision after " + row.reminders() + " reminder(s); the action is not approved");
        write(slot, next, new ApprovalStore.AuditEntry(ACTOR, EventType.ESCALATED, payload, now), Kind.ESCALATE,
            null);
      }
      return Behaviors.same();
    }

    // ---- writes

    private void write(Slot slot, PendingApproval next, ApprovalStore.AuditEntry event, Kind kind, Decide decide) {
      long op = ++ops;
      slot.op = op;
      slot.kind = kind;
      slot.decide = decide;
      timers.cancel(dueKey(slot));
      PendingApproval expected = slot.row;
      RowKey key = key(expected);
      ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> deps.store().transition(expected, next, event), blocking),
          (row, err) -> new Written(incarnation, key, op, row, err));
    }

    private Behavior<Command> onWritten(Written m) {
      Slot slot = slots.get(m.key());
      if (slot == null || slot.op != m.op()) {
        return Behaviors.same();
      }
      Kind kind = slot.kind;
      Decide d = slot.decide;
      slot.op = 0;
      slot.decide = null;
      if (m.error() == null && m.row().isEmpty() && d != null) {
        // The row changed meanwhile (an escalation, a withdrawal): re-read it, then decide on what it says now.
        slot.deferred.addFirst(d);
        refreshNow(slot);
        return Behaviors.same();
      }
      if (m.error() != null || m.row().isEmpty()) {
        if (d != null) {
          // The store rolled the transaction back: nothing changed (or the row had changed: already decided).
          d.replyTo().tell(new Refused(m.error() == null ? Refusal.ALREADY_DECIDED
              : unwrap(m.error()) instanceof ApprovalStore.OutcomeUnknownException ? Refusal.OUTCOME_UNKNOWN
              : Refusal.STORE_UNAVAILABLE));
        }
        if (m.error() != null) {
          Throwable cause = m.error() instanceof java.util.concurrent.CompletionException ce && ce.getCause() != null
              ? ce.getCause() : m.error();
          ctx.getLog().warn("approval request {}: {} write failed, re-reading it in {}: {}", slot.row.actionId(),
              kind, deps.retryDelay(), cause.getClass().getSimpleName());
          if (kind == Kind.ATTEMPT || kind == Kind.EXECUTED || kind == Kind.FAILED) {
            slot.waitingRetry = true;
          }
          refreshLater(slot);
        } else {
          refreshNow(slot);
        }
        return Behaviors.same();
      }
      PendingApproval row = m.row().get();
      slot.row = row;
      switch (kind) {
        case REMIND -> tellListener(l -> l.reminded(row));
        case ESCALATE -> tellListener(l -> l.escalated(row));
        case DECISION -> {
          d.replyTo().tell(new Accepted(row));
          tellListener(l -> l.decided(row));
        }
        case DENY -> tellListener(l -> l.decided(row));
        case ATTEMPT -> slot.waitingRetry = true;
        case EXECUTED -> tellListener(l -> l.executed(row));
        case FAILED -> tellListener(l -> l.failed(row));
      }
      settle(slot);
      return Behaviors.same();
    }

    private void refreshNow(Slot slot) {
      long op = ++ops;
      slot.op = op;
      RowKey key = key(slot.row);
      ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> deps.store().find(key.orgId(), key.actionId()), blocking),
          (row, err) -> new Refreshed(incarnation, key, op, row, err));
    }

    private void refreshLater(Slot slot) {
      long op = ++ops;
      slot.op = op;
      timers.startSingleTimer(List.of("refresh", key(slot.row)), new Refresh(incarnation, key(slot.row), op),
          deps.retryDelay());
    }

    private Behavior<Command> onRefresh(Refresh m) {
      Slot slot = slots.get(m.key());
      if (slot != null && slot.op == m.op()) {
        refreshNow(slot);
      }
      return Behaviors.same();
    }

    private Behavior<Command> onRefreshed(Refreshed m) {
      Slot slot = slots.get(m.key());
      if (slot == null || slot.op != m.op()) {
        return Behaviors.same();
      }
      if (m.error() != null) {
        refreshLater(slot);
        return Behaviors.same();
      }
      slot.op = 0;
      if (m.row().isEmpty()) {
        drop(slot, Refusal.NOT_FOUND);
        return Behaviors.same();
      }
      // Review finding 4: whatever the stored row says now, its timers are re-armed from its stored due time.
      slot.row = m.row().get();
      settle(slot);
      return Behaviors.same();
    }

    // ---- execution (NFR-01, FR-18)

    private void startRun(Slot slot) {
      PendingApproval row = slot.row;
      if (!listed(row)) {
        fail(slot, "action type " + row.action().actionType() + " is not listed by the plugin; the action did not run");
        return;
      }
      long op = ++ops;
      slot.op = op;
      RowKey key = key(row);
      ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> deps.audit().events(row.orgId(), row.sessionId()), blocking),
          (events, err) -> err != null
              ? new AuditRead(incarnation, key, op, false, false, err)
              : new AuditRead(incarnation, key, op, org.enrollcheck.core.action.ExecutionGate.approvedInAudit(events,
                  row.actionId()), org.enrollcheck.core.action.ExecutionGate.executedInAudit(events, row.actionId()),
                  null));
    }

    private Behavior<Command> onAuditRead(AuditRead m) {
      Slot slot = slots.get(m.key());
      if (slot == null || slot.op != m.op()) {
        return Behaviors.same();
      }
      slot.op = 0;
      if (m.error() != null) {
        ctx.getLog().warn("approval request {}: could not read the audit log, trying again in {}",
            slot.row.actionId(), deps.retryDelay());
        slot.waitingRetry = true;
        settle(slot);
        return Behaviors.same();
      }
      if (!m.approved()) {
        // Review finding 2: an APPROVED row without its logged decision never runs.
        fail(slot, "the APPROVED decision is not in the audit log; the action did not run");
        return Behaviors.same();
      }
      slot.executedLogged = m.executedLogged();
      run(slot);
      return Behaviors.same();
    }

    private void run(Slot slot) {
      PendingApproval row = slot.row;
      long op = ++ops;
      slot.op = op;
      var cancelled = new java.util.concurrent.atomic.AtomicBoolean();
      slot.cancelRun = cancelled;
      RowKey key = key(row);
      Set<String> listed = deps.listedTypes().apply(row.pluginId());
      ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> {
        if (cancelled.get()) {
          throw new java.util.concurrent.CancellationException("execution deadline passed before it started");
        }
        try {
          return org.enrollcheck.core.action.ExecutionGate.execute(deps.executor(), row.orgId(), row.sessionId(),
              row.packetId(), row.action(), listed);
        } catch (java.io.IOException e) {
          throw new java.io.UncheckedIOException(e);
        }
      }, blocking), (ref, err) -> new Ran(incarnation, key, op, ref, err));
      timers.startSingleTimer(List.of("run", key), new RunTimedOut(incarnation, key, op), deps.executionTimeout());
    }

    private Behavior<Command> onRunTimedOut(RunTimedOut m) {
      Slot slot = slots.get(m.key());
      if (slot == null || slot.op != m.op()) {
        return Behaviors.same();
      }
      slot.cancelRun.set(true);
      slot.op = 0;
      attemptFailed(slot, "the executor did not finish within " + deps.executionTimeout());
      return Behaviors.same();
    }

    private Behavior<Command> onRan(Ran m) {
      Slot slot = slots.get(m.key());
      if (slot == null || slot.op != m.op()) {
        return Behaviors.same();
      }
      timers.cancel(List.of("run", m.key()));
      slot.op = 0;
      if (m.error() != null) {
        Throwable cause = m.error() instanceof java.util.concurrent.CompletionException ce && ce.getCause() != null
            ? ce.getCause() : m.error();
        attemptFailed(slot, String.valueOf(cause));
        return Behaviors.same();
      }
      PendingApproval row = slot.row;
      ApprovalStore.AuditEntry event = null;
      if (!slot.executedLogged) {
        event = new ApprovalStore.AuditEntry(EXECUTOR, EventType.ACTION_EXECUTED, Map.of(
            "actionId", row.actionId(), "actionType", row.action().actionType(), "outboxFile", m.ref(),
            "approvedBy", String.valueOf(row.decidedBy())), deps.clock().instant());
      }
      write(slot, row.executed(m.ref()), event, Kind.EXECUTED, null);
      return Behaviors.same();
    }

    /** Review finding 9: a failed run is tried again later; after the last attempt the request ends FAILED. */
    private void attemptFailed(Slot slot, String cause) {
      PendingApproval row = slot.row;
      if (row.attempts() + 1 >= deps.executorMaxAttempts()) {
        PendingApproval next = row.failedAttempt();
        fail(slot, next, "the executor failed " + next.attempts() + " time(s); last: " + cause);
        return;
      }
      ctx.getLog().warn("approval request {}: execution attempt {} failed", row.actionId(), row.attempts() + 1);
      write(slot, row.failedAttempt(), null, Kind.ATTEMPT, null);
    }

    private void fail(Slot slot, String why) {
      fail(slot, slot.row, why);
    }

    /** The request ends FAILED with one ERROR event; its action keeps its status and never runs. */
    private void fail(Slot slot, PendingApproval from, String why) {
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("step", "execution");
      payload.put("actionId", from.actionId());
      payload.put("cause", why);
      write(slot, from.failed(why), new ApprovalStore.AuditEntry(ACTOR, EventType.ERROR, payload,
          deps.clock().instant()), Kind.FAILED, null);
    }

    private Behavior<Command> onRetryRun(RetryRun m) {
      Slot slot = slots.get(m.key());
      if (slot != null && slot.waitingRetry) {
        slot.waitingRetry = false;
        settle(slot);
      }
      return Behaviors.same();
    }

    // ---- per-request bookkeeping

    /**
     * Called whenever no call is in flight for the request: drops a finished request, handles deferred decisions in
     * order, and otherwise arms what the stored row calls for.
     */
    private void settle(Slot slot) {
      while (!slot.busy() && !slot.deferred.isEmpty() && slot.row.state().unfinished()) {
        decideOn(slot, slot.deferred.poll());
      }
      if (slot.busy()) {
        return;
      }
      if (!slot.row.state().unfinished()) {
        drop(slot, Refusal.ALREADY_DECIDED);
        return;
      }
      arm(slot);
    }

    private void arm(Slot slot) {
      timers.cancel(dueKey(slot));
      PendingApproval row = slot.row;
      switch (row.state()) {
        case OPEN -> {
          if (!listed(row)) {
            // FR-16: an action type the plugin doesn't list is denied, as in wait mode.
            Instant now = deps.clock().instant();
            PendingApproval next = row.denied(DENIED_BY,
                "action type " + row.action().actionType() + " is not listed by the plugin", now);
            write(slot, next, new ApprovalStore.AuditEntry(ACTOR, EventType.APPROVAL_DECIDED,
                decisionPayload(next, "REJECTED", null), now), Kind.DENY, null);
            return;
          }
          java.time.Duration delay = java.time.Duration.between(deps.clock().instant(), row.nextDueAt());
          timers.startSingleTimer(dueKey(slot), new Due(incarnation, key(row)),
              delay.isNegative() ? java.time.Duration.ZERO : delay);
        }
        case APPROVED -> {
          if (slot.waitingRetry) {
            timers.startSingleTimer(List.of("retry", key(row)), new RetryRun(incarnation, key(row)),
                deps.retryDelay());
          } else {
            startRun(slot);
          }
        }
        default -> {
          // ESCALATED: nothing runs by itself; it waits for an Org admin (FR-17).
        }
      }
    }

    private void drop(Slot slot, Refusal forDeferred) {
      RowKey key = key(slot.row);
      slots.remove(key);
      timers.cancel(dueKey(slot));
      Instant now = deps.clock().instant();
      for (Decide d : slot.deferred) {
        d.replyTo().tell(new Refused(now.isAfter(d.deadline()) ? Refusal.TOO_LATE : forDeferred));
      }
      slot.deferred.clear();
    }

    private boolean listed(PendingApproval row) {
      return deps.listedTypes().apply(row.pluginId()).contains(row.action().actionType());
    }

    private void tellListener(java.util.function.Consumer<org.enrollcheck.core.approval.ApprovalListener> call) {
      try {
        call.accept(deps.listener());
      } catch (RuntimeException e) {
        ctx.getLog().warn("approval listener failed: {}", e.getClass().getSimpleName());
      }
    }

    private static Throwable unwrap(Throwable t) {
      return t instanceof java.util.concurrent.CompletionException ce && ce.getCause() != null ? ce.getCause() : t;
    }

    private static RowKey key(PendingApproval row) {
      return new RowKey(row.orgId(), row.actionId());
    }

    private static Object dueKey(Slot slot) {
      return List.of("due", key(slot.row));
    }
  }
}
