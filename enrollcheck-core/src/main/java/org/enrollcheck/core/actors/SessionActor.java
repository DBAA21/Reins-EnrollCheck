package org.enrollcheck.core.actors;

import akka.Done;
import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.DispatcherSelector;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.TimerScheduler;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.requirements.RuleEngine;
import org.enrollcheck.core.requirements.RuleResult;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.ExtractedDocument;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.core.config.EnrollCheckSettings;

/**
 * Reviews one packet, then stops itself (FR-06). Each phase is its own Behavior, and the
 * {@link ReviewConfig} picks the path (SPEC section 9):
 *
 * <ul>
 *   <li>LLM_ONLY: baseline, reporting.
 *   <li>GROUNDED: loading graph, retrieving, extracting, (rules run in code), proposing, reporting.
 *   <li>FULL: as GROUNDED, then judging (with up to {@code judge.max-revise-rounds} revising rounds in
 *       between, FR-14) and approving before reporting.
 * </ul>
 *
 * <p>Every ask has a timeout. A failed or timed-out step logs ERROR and ends the session with a
 * FAILED partial report, never a hang (FR-23); a cap hit ends it with BUDGET_EXCEEDED (NFR-06).
 * Approval decisions arrive through a message adapter. ApprovalActor reminds and then escalates
 * (FR-17); the session's own timer is only a backstop. A missing decision never approves (NFR-01).
 */
public final class SessionActor {

  public sealed interface Command {}

  private record GraphLoaded() implements Command {}

  private record Retrieved(RetrieverActor.Passages passages) implements Command {}

  private record Extracted(ReviewerActor.Extraction extraction) implements Command {}

  private record Proposed(ReviewerActor.Proposals proposals) implements Command {}

  private record Judged(JudgeActor.Verdicts verdicts) implements Command {}

  private record Revised(ReviewerActor.Proposals revisions) implements Command {}

  private record StepFailed(String step, Throwable cause) implements Command {}

  private record Decided(ApprovalActor.ApprovalDecision decision) implements Command {}

  private record ApprovalTimedOut(String actionId) implements Command {}

  private record Executed(String actionId, String outboxRef, Throwable error) implements Command {}

  private record ExecutionTimedOut(String actionId) implements Command {}

  private record ReportWritten(ReviewReport report, String location, Throwable error) implements Command {}

  private record Flushed(ReviewReport report, Throwable auditError) implements Command {}

  private record AuditConfirmed(String actionId, Throwable error) implements Command {}

  private record FinalReport(ReviewReport report) implements Command {}

  private record HandedOff(Throwable error) implements Command {}

  private record HandOffTimedOut() implements Command {}

  /** How long the session waits for the audit log to confirm what it has written so far. */
  private static final java.time.Duration FLUSH_TIMEOUT = java.time.Duration.ofSeconds(5);

  /** Sent to the supervisor when the session is done, just before it stops. */
  public record Finished(String sessionId, ReviewReport report) {}

  public static Behavior<Command> create(
      String sessionId, Packet packet, EnrollCheckPlugin plugin, SessionDeps deps,
      ActorRef<ApprovalActor.Command> approvals, ActorRef<Finished> replyTo) {
    return create(sessionId, packet, ReviewConfig.FULL, plugin, deps, approvals, replyTo);
  }

  public static Behavior<Command> create(
      String sessionId, Packet packet, ReviewConfig config, EnrollCheckPlugin plugin, SessionDeps deps,
      ActorRef<ApprovalActor.Command> approvals, ActorRef<Finished> replyTo) {
    return create(sessionId, packet, config, plugin, deps, approvals, replyTo, null);
  }

  /** {@code progress}, if not null, is told every trajectory event as it is written (UI-04). */
  public static Behavior<Command> create(
      String sessionId, Packet packet, ReviewConfig config, EnrollCheckPlugin plugin, SessionDeps deps,
      ActorRef<ApprovalActor.Command> approvals, ActorRef<Finished> replyTo,
      ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress) {
    return create(OrgId.DEVELOPER, sessionId, packet, config, plugin, deps, approvals, replyTo, progress);
  }

  /** A session of one organization (TI-01): its audit log, graph load and outbox are that organization's. */
  public static Behavior<Command> create(
      OrgId orgId, String sessionId, Packet packet, ReviewConfig config, EnrollCheckPlugin plugin, SessionDeps deps,
      ActorRef<ApprovalActor.Command> approvals, ActorRef<Finished> replyTo,
      ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress) {
    return create(orgId, sessionId, packet, config, plugin, deps, approvals, replyTo, progress, null);
  }

  /**
   * {@code approvalDeps} in hand-off mode: a FULL session stores its proposed actions as approval requests and ends
   * ({@code handingOff}) instead of waiting for decisions. Null, or wait mode: the session waits as before.
   */
  public static Behavior<Command> create(
      OrgId orgId, String sessionId, Packet packet, ReviewConfig config, EnrollCheckPlugin plugin, SessionDeps deps,
      ActorRef<ApprovalActor.Command> approvals, ActorRef<Finished> replyTo,
      ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress, ApprovalDeps approvalDeps) {
    return Behaviors.setup(ctx -> Behaviors.withTimers(timers ->
        new SessionActor(ctx, timers, orgId, sessionId, packet, config, plugin, deps, approvals, replyTo, progress,
            approvalDeps).start()));
  }

  private final ActorContext<Command> ctx;
  private final TimerScheduler<Command> timers;
  private final OrgId orgId;
  private final String sessionId;
  private final Packet packet;
  private final ReviewConfig config;
  private final EnrollCheckPlugin plugin;
  private final SessionDeps deps;
  private final EnrollCheckSettings settings;
  private final ActorRef<ApprovalActor.Command> approvals;
  /** Hand-off mode when set (and its mode is HAND_OFF); null in wait mode. */
  private final ApprovalDeps approvalDeps;
  private final ActorRef<Finished> replyTo;
  private final Instant startedAt;
  private final String auditLocation;
  private final Trajectory trajectory;
  private final ActorRef<TrajectoryLogger.Command> logger;
  private final ActorRef<RetrieverActor.Command> retriever;
  private final ActorRef<ReviewerActor.Command> reviewer;
  private final ActorRef<JudgeActor.Command> judge;
  private final ActorRef<ApprovalActor.ApprovalDecision> decisionAdapter;
  private final Executor blocking;
  /** Requirements whose appliesWhen holds for this packet (FR-05). */
  private final Set<String> applicable;
  /**
   * Findings the Judge rejected that are waiting for the Reviewer's revision. If the session fails
   * before they come back, they end UNVERIFIED rather than silently REJECTED (FR-13, FR-14).
   */
  private final Set<String> openRejections = new java.util.HashSet<>();

  private SessionActor(
      ActorContext<Command> ctx, TimerScheduler<Command> timers, OrgId orgId, String sessionId, Packet packet,
      ReviewConfig config,
      EnrollCheckPlugin plugin, SessionDeps deps, ActorRef<ApprovalActor.Command> approvals,
      ActorRef<Finished> replyTo, ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress,
      ApprovalDeps approvalDeps) {
    this.ctx = ctx;
    this.approvalDeps = approvalDeps != null && approvalDeps.handOff() ? approvalDeps : null;
    this.timers = timers;
    this.orgId = orgId;
    this.sessionId = sessionId;
    this.packet = packet;
    this.config = config;
    this.plugin = plugin;
    this.deps = deps;
    this.settings = deps.settings();
    this.approvals = approvals;
    this.replyTo = replyTo;
    this.startedAt = deps.clock().instant();
    this.auditLocation = deps.audit().location(orgId, sessionId);
    var blockingSelector = DispatcherSelector.fromConfig(EnrollCheckSettings.BLOCKING_DISPATCHER);
    this.blocking = ctx.getSystem().dispatchers().lookup(blockingSelector);
    this.logger = ctx.spawn(TrajectoryLogger.create(orgId, sessionId, deps.audit(), deps.clock(), progress),
        "trajectory", blockingSelector);
    this.trajectory = new Trajectory(logger, "session");
    this.retriever = ctx.spawn(
        RetrieverActor.create(org.enrollcheck.core.plugin.ScopedPlugin.scopeOf(orgId, plugin), plugin.id(),
            OrgRequirementKnowledge.wrap(deps.knowledge().apply(plugin), plugin), trajectory.as("retriever")),
        "retriever");
    this.reviewer = ctx.spawn(ReviewerActor.supervised(
        plugin, deps.llm(), retriever, settings, trajectory.as("reviewer"), deps.workerMinBackoff()), "reviewer");
    this.judge = ctx.spawn(deps.judge().create(plugin, trajectory.as("judge")), "judge");
    this.applicable = plugin.requirements().requirements().stream()
        .filter(r -> r.appliesWhen().test(packet.attributes()))
        .map(Requirement::id)
        .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    this.decisionAdapter = ctx.messageAdapter(ApprovalActor.ApprovalDecision.class, Decided::new);
  }

  /** What the session has so far. Immutable; each phase passes a new copy on. */
  private record State(
      Usage usage,
      List<ScoredPassage> passages,
      Map<String, ExtractedDocument> extracted,
      List<Finding> findings,
      List<Action> actions) {

    static State initial() {
      return new State(Usage.NONE, List.of(), Map.of(), List.of(), List.of());
    }

    State plusUsage(Usage u) {
      return new State(usage.plus(u), passages, extracted, findings, actions);
    }

    State withPassages(List<ScoredPassage> p) {
      return new State(usage, List.copyOf(p), extracted, findings, actions);
    }

    State withExtracted(Map<String, ExtractedDocument> e) {
      return new State(usage, passages, Map.copyOf(e), findings, actions);
    }

    State withFindings(List<Finding> f) {
      return new State(usage, passages, extracted, List.copyOf(f), actions);
    }

    State withActions(List<Action> a) {
      return new State(usage, passages, extracted, findings, List.copyOf(a));
    }
  }

  // ---- phases ------------------------------------------------------------------------------

  private Behavior<Command> start() {
    Map<String, Object> started = Map.of(
        "packetId", packet.packetId(), "pluginId", plugin.id(), "asOfDate", packet.asOfDate().toString(),
        "config", config.name(), "model", deps.llm().model(), "effort", settings.effort(), "caps", settings.caps(),
        "applicableRequirements", List.copyOf(applicable), "judgeModel", deps.judgeLlm().model());
    var changes = orgRequirementsLog(plugin);
    if (!changes.isEmpty()) {
      // KL-04, KL-05: the organization's requirement changes this review applies, and the policy behind each.
      started = new LinkedHashMap<>(started);
      started.put("orgRequirements", changes);
    }
    trajectory.log(EventType.SESSION_STARTED, started);
    trajectory.log(EventType.PACKET_LOADED, Map.of("documents", packet.documents()));
    if (config == ReviewConfig.LLM_ONLY) {
      return startBaseline(State.initial());
    }
    ctx.askWithStatus(akka.Done.class, retriever, settings.retrieverTimeout(),
        r -> new RetrieverActor.LoadPacket(packet, applicable, r),
        (res, err) -> err != null ? new StepFailed("graph load", err) : new GraphLoaded());
    return loadingGraph(State.initial());
  }

  /** The applied requirement changes as the audit log records them; empty without changes. */
  static List<Map<String, Object>> orgRequirementsLog(EnrollCheckPlugin plugin) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (var c : org.enrollcheck.core.plugin.ScopedPlugin.mergedOf(plugin).applied()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("overrideId", c.overrideId());
      row.put("requirementId", c.requirementId());
      if (c instanceof org.enrollcheck.core.requirements.OrgRequirement.Tightened t) {
        row.put("kind", "TIGHTEN");
        row.put("check", t.checkKind());
        row.put("value", t.value());
        row.put("unit", t.unit());
      } else {
        row.put("kind", "ADD");
        row.put("check", "presence");
      }
      row.put("policyChunkId", c.policyChunkId());
      out.add(row);
    }
    return out;
  }

  // ---- config 1: the model alone ------------------------------------------------------------

  private Behavior<Command> startBaseline(State s) {
    if (applicable.isEmpty()) {
      ctx.getSelf().tell(new Proposed(new ReviewerActor.Proposals(List.of(), Usage.NONE)));
    } else {
      ctx.askWithStatus(ReviewerActor.Proposals.class, reviewer, settings.reviewerTimeout(),
          r -> new ReviewerActor.Baseline(packet, applicable, settings.caps(), s.usage(), r),
          (res, err) -> err != null ? new StepFailed("baseline", err) : new Proposed(res));
    }
    return Behaviors.receive(Command.class)
        .onMessage(Proposed.class, m -> unverified(s, m))
        .onMessage(StepFailed.class, m -> failed(s, m))
        .build();
  }

  /** Configs 1 and 2 end here: findings stay PROPOSED, and with nothing VERIFIED no action is built. */
  private Behavior<Command> unverified(State s, Proposed m) {
    return unverified(s, m.proposals().findings(), m.proposals().usage());
  }

  private Behavior<Command> unverified(State s, List<Finding> proposed, Usage usage) {
    List<Finding> all = new ArrayList<>(s.findings());
    all.addAll(proposed);
    for (Finding f : all) {
      trajectory.log(EventType.FINDING_PROPOSED, Map.of("finding", f));
    }
    return reporting(s.plusUsage(usage).withFindings(all), SessionStatus.COMPLETED, null);
  }

  // ---- configs 2 and 3 ------------------------------------------------------------------------

  private Behavior<Command> loadingGraph(State s) {
    return Behaviors.receive(Command.class)
        .onMessage(GraphLoaded.class, m -> {
          ctx.askWithStatus(RetrieverActor.Passages.class, retriever, settings.retrieverTimeout(),
              r -> new RetrieverActor.Retrieve(applicable, r),
              (res, err) -> err != null ? new StepFailed("retrieval", err) : new Retrieved(res));
          return retrieving(s);
        })
        .onMessage(StepFailed.class, m -> failed(s, m))
        .build();
  }

  private Behavior<Command> retrieving(State s) {
    return Behaviors.receive(Command.class)
        .onMessage(Retrieved.class, m -> {
          State next = s.withPassages(m.passages().hits());
          ctx.askWithStatus(ReviewerActor.Extraction.class, reviewer, settings.reviewerTimeout(),
              r -> new ReviewerActor.ExtractFields(packet, settings.caps(), next.usage(), r),
              (res, err) -> err != null ? new StepFailed("extraction", err) : new Extracted(res));
          return extracting(next);
        })
        .onMessage(StepFailed.class, m -> failed(s, m))
        .build();
  }

  private Behavior<Command> extracting(State s) {
    return Behaviors.receive(Command.class)
        .onMessage(Extracted.class, m -> {
          State next = s.plusUsage(m.extraction().usage()).withExtracted(m.extraction().documents());
          if (applicable.isEmpty()) {
            ctx.getSelf().tell(new Proposed(new ReviewerActor.Proposals(List.of(), Usage.NONE)));
          } else {
            // FR-11: the Reviewer runs the deterministic checks as its check_requirement tool.
            ctx.askWithStatus(ReviewerActor.Proposals.class, reviewer, settings.reviewerTimeout(),
                r -> new ReviewerActor.ProposeFindings(packet, applicable, next.extracted(), next.passages(), true,
                    settings.caps(), next.usage(), r),
                (res, err) -> err != null ? new StepFailed("proposal", err) : new Proposed(res));
          }
          return proposing(next);
        })
        .onMessage(StepFailed.class, m -> failed(s, m))
        .build();
  }

  /**
   * FR-11 coverage: every requirement the Reviewer did not check with its tool (including those that don't apply)
   * is checked here, logged with {@code invokedBy: session}, so recall never depends on the model remembering a
   * tool. Rule findings come first, in requirements.yaml order, then the Reviewer's own findings.
   */
  /** The findings of completeChecks, and the first error a plugin rule threw (null if none). */
  private record Checks(List<Finding> findings, RuntimeException error) {}

  private Checks completeChecks(State s, ReviewerActor.Proposals proposals) {
    Map<String, List<Finding>> ruleFindings = new LinkedHashMap<>();
    List<Finding> own = new ArrayList<>();
    for (Finding f : proposals.findings()) {
      if (f.origin() == Origin.RULE) {
        ruleFindings.computeIfAbsent(f.requirementId(), k -> new ArrayList<>()).add(f);
      } else {
        own.add(f);
      }
    }
    var engine = new RuleEngine(plugin);
    var facts = new PacketFacts(packet, s.extracted());
    List<Finding> out = new ArrayList<>();
    RuntimeException error = null;
    for (var req : plugin.requirements().requirements()) {
      if (!proposals.checkedRequirements().contains(req.id())) {
        List<RuleResult> results;
        try {
          results = engine.runRequirement(facts, req.id());
        } catch (RuntimeException e) {
          // One broken rule fails the session (FR-23), but every other requirement is still checked and reported.
          error = error == null ? e : error;
          results = List.of();
        }
        for (RuleResult r : results) {
          Map<String, Object> payload = new LinkedHashMap<>();
          payload.put("ruleId", r.ruleId());
          payload.put("requirementId", r.requirementId());
          payload.put("outcome", r.outcome().name());
          payload.put("findingIds", r.findings().stream().map(Finding::findingId).toList());
          if (!r.notes().isEmpty()) {
            payload.put("notes", r.notes());
          }
          payload.put("invokedBy", "session");
          trajectory.as("rules").log(EventType.RULE_RESULT, payload);
          ruleFindings.computeIfAbsent(req.id(), k -> new ArrayList<>()).addAll(r.findings());
        }
      }
      out.addAll(ruleFindings.getOrDefault(req.id(), List.of()));
    }
    out.addAll(own);
    return new Checks(out, error);
  }

  private Behavior<Command> proposing(State s) {
    return Behaviors.receive(Command.class)
        .onMessage(Proposed.class, m -> !config.verifies(), m -> {
          Checks checks = completeChecks(s, m.proposals());
          if (checks.error() != null) {
            // A broken plugin rule still gives a FAILED partial report, not a dead session (FR-23).
            return failed(s.plusUsage(m.proposals().usage()).withFindings(checks.findings()),
                new StepFailed("rules", checks.error()));
          }
          return unverified(s, checks.findings(), m.proposals().usage());
        })
        .onMessage(Proposed.class, m -> {
          Checks checks = completeChecks(s, m.proposals());
          if (checks.error() != null) {
            return failed(s.plusUsage(m.proposals().usage()).withFindings(checks.findings()),
                new StepFailed("rules", checks.error()));
          }
          List<Finding> all = new ArrayList<>(s.findings());
          all.addAll(checks.findings());
          State next = s.plusUsage(m.proposals().usage()).withFindings(all);
          for (Finding f : all) {
            trajectory.log(EventType.FINDING_PROPOSED, Map.of("finding", f));
          }
          askJudge(all, 0, next);
          return judging(next, 0);
        })
        .onMessage(StepFailed.class, m -> {
          // FR-23: a failed proposal still reports the deterministic findings: the Reviewer's own checks (carried
          // by its failure) plus the session's checks of the rest. A rule error here is logged; the proposal's
          // failure stays the session's error.
          var partial = m.cause() instanceof ReviewFailure rf && rf.partial() != null
              ? rf.partial() : new ReviewerActor.Proposals(List.of(), Usage.NONE);
          Checks checks = completeChecks(s, partial);
          if (checks.error() != null) {
            trajectory.log(EventType.ERROR, Map.of("step", "rules", "cause", String.valueOf(checks.error())));
          }
          return failed(s.withFindings(checks.findings()), m);
        })
        .build();
  }

  private void askJudge(List<Finding> findings, int round, State s) {
    boolean lastRound = round >= settings.maxReviseRounds();
    String step = round == 0 ? "judge" : "judge (round " + round + ")";
    ctx.askWithStatus(JudgeActor.Verdicts.class, judge, settings.judgeTimeout(),
        r -> new JudgeActor.Verify(packet, findings, round, lastRound, settings.caps(), s.usage(), r),
        (res, err) -> err != null ? new StepFailed(step, err) : new Judged(res));
  }

  /**
   * Waits for the Judge's verdicts on round {@code round}. Findings it left REJECTED (LLM findings
   * before the last round) go back to the Reviewer (FR-14); when none are left, actions follow.
   */
  private Behavior<Command> judging(State s, int round) {
    return Behaviors.receive(Command.class)
        .onMessage(Judged.class, m -> {
          State next = s.plusUsage(m.verdicts().usage()).withFindings(merge(s.findings(), m.verdicts().findings()));
          // FR-14 and the owner's rule-finding decision, enforced here whatever Judge is plugged in: only LLM
          // findings before the last round go back to the Reviewer; any other rejection is final, UNVERIFIED.
          List<Finding> rejected = new ArrayList<>();
          List<Finding> forced = new ArrayList<>();
          for (Finding f : m.verdicts().findings()) {
            if (f.status() != FindingStatus.REJECTED) {
              continue;
            }
            if (f.origin() == org.enrollcheck.core.model.Origin.LLM && round < settings.maxReviseRounds()) {
              rejected.add(f);
            } else {
              Finding u = f.withVerdict(FindingStatus.UNVERIFIED, f.verdictReason());
              logFinalVerdict(u, "REJECTED", "session-policy", round);
              forced.add(u);
            }
          }
          State judged = next.withFindings(merge(next.findings(), forced));
          if (rejected.isEmpty()) {
            return afterJudging(judged.withActions(proposeActions(judged.findings())));
          }
          rejected.forEach(f -> openRejections.add(f.findingId()));
          int nextRound = round + 1;
          ctx.askWithStatus(ReviewerActor.Proposals.class, reviewer, settings.reviewerTimeout(),
              r -> new ReviewerActor.Revise(packet, applicable, rejected, judged.passages(), settings.caps(),
                  judged.usage(), r),
              (res, err) -> err != null ? new StepFailed("revision (round " + nextRound + ")", err) : new Revised(res));
          return revising(judged, nextRound);
        })
        .onMessage(StepFailed.class, m -> failed(s, m))
        .build();
  }

  /** Waits for the Reviewer's revisions, then sends the revised findings to the Judge for round {@code round}. */
  private Behavior<Command> revising(State s, int round) {
    return Behaviors.receive(Command.class)
        .onMessage(Revised.class, m -> {
          List<Finding> revised = new ArrayList<>();
          for (Finding f : m.revisions().findings()) {
            openRejections.remove(f.findingId());
            if (f.status() == FindingStatus.REJECTED) {
              logFinalVerdict(f, "REJECTED", "reviewer-withdrawal", round);
            } else {
              trajectory.log(EventType.FINDING_PROPOSED, Map.of("finding", f, "round", round));
              revised.add(f);
            }
          }
          State next = s.plusUsage(m.revisions().usage()).withFindings(merge(s.findings(), m.revisions().findings()));
          if (revised.isEmpty()) {
            return afterJudging(next.withActions(proposeActions(next.findings())));
          }
          askJudge(revised, round, next);
          return judging(next, round);
        })
        .onMessage(StepFailed.class, m -> failed(s, m))
        .build();
  }

  /** A final VERDICT event logged by the session (withdrawal, policy, or a loop cut short). */
  private void logFinalVerdict(Finding f, String verdict, String by, Integer round) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("findingId", f.findingId());
    payload.put("verdict", verdict);
    payload.put("status", f.status().name());
    payload.put("reason", f.verdictReason());
    payload.put("by", by);
    if (round != null) {
      payload.put("round", round);
    }
    payload.put("final", true);
    trajectory.log(EventType.VERDICT, payload);
  }

  /** {@code current} with each finding replaced by its newer version from {@code updates}, same order. */
  private static List<Finding> merge(List<Finding> current, List<Finding> updates) {
    Map<String, Finding> byId = new LinkedHashMap<>();
    updates.forEach(f -> byId.put(f.findingId(), f));
    return current.stream().map(f -> byId.getOrDefault(f.findingId(), f)).toList();
  }

  /** One action per plugin-listed action type, built only from VERIFIED findings (FR-15). */
  private List<Action> proposeActions(List<Finding> findings) {
    List<Finding> verified = findings.stream().filter(f -> f.status() == FindingStatus.VERIFIED).toList();
    if (verified.isEmpty()) {
      return List.of();
    }
    String list = draftList(verified, id -> plugin.requirements().requirement(id).map(Requirement::documentType)
        .orElse(null));
    List<Action> out = new ArrayList<>();
    int n = 1;
    for (ActionType t : plugin.actionsRequiringApproval().stream()
        .sorted(java.util.Comparator.comparing(ActionType::id)).toList()) {
      String draft = t.draftTemplate().replace("{{packetId}}", packet.packetId()).replace("{{findings}}", list);
      // DR-02: a UUID, so action ids are unique across packets and organizations.
      Action a = new Action(java.util.UUID.randomUUID().toString(), t.id(), t.recipientRole(), draft,
          verified.stream().map(Finding::findingId).toList(), ActionStatus.PROPOSED, null);
      trajectory.log(EventType.ACTION_PROPOSED, Map.of("action", a));
      out.add(a);
    }
    return out;
  }

  /**
   * The draft's list of issues, one line per issue, as the recipient reads it: no internal ids. A document reported
   * missing by more than one requirement (say a checklist requirement and an organization's added one for the same
   * document type) is listed once, as is any line that repeats word for word. {@code documentTypeOf}: a requirement
   * id's document type, or null.
   */
  static String draftList(List<Finding> verified, java.util.function.Function<String, String> documentTypeOf) {
    Set<String> seen = new java.util.HashSet<>();
    List<String> lines = new ArrayList<>();
    for (Finding f : verified) {
      String line = "- " + f.description();
      String type = f.type() == FindingType.MISSING ? documentTypeOf.apply(f.requirementId()) : null;
      boolean fresh = seen.add("line:" + line);
      if (type != null) {
        fresh = seen.add("missing:" + type) && fresh;
      }
      if (fresh) {
        lines.add(line);
      }
    }
    return String.join("\n", lines);
  }

  /** Wait mode: ask for each decision in turn. Hand-off mode: store the requests and end. */
  private Behavior<Command> afterJudging(State s) {
    return approvalDeps != null ? handingOff(s) : approving(s, 0);
  }

  /**
   * Hand-off mode (DR-11, review finding 1): the session itself stores one approval request per proposed action, on
   * the blocking dispatcher, before SESSION_COMPLETED. Only once they are stored does it log APPROVAL_REQUESTED and
   * complete with the actions PENDING_APPROVAL; the durable ApprovalActor then owns them. A failed (or timed-out)
   * write ends the session FAILED, and no action is pending anywhere.
   */
  private Behavior<Command> handingOff(State s) {
    if (s.actions().isEmpty()) {
      return reporting(s, SessionStatus.COMPLETED, null);
    }
    Instant now = approvalDeps.clock().instant();
    List<org.enrollcheck.core.approval.PendingApproval> rows = s.actions().stream()
        .map(a -> org.enrollcheck.core.approval.PendingApproval.open(orgId, sessionId, packet.packetId(), plugin.id(),
            a, now, approvalDeps.timing()))
        .toList();
    var store = approvalDeps.store();
    ctx.pipeToSelf(CompletableFuture.runAsync(() -> store.insert(rows), blocking), (done, err) -> new HandedOff(err));
    timers.startSingleTimer("hand-off", new HandOffTimedOut(), settings.executionTimeout());
    return Behaviors.receive(Command.class)
        .onMessage(HandedOff.class, m -> {
          timers.cancel("hand-off");
          if (m.error() != null) {
            Throwable cause = m.error() instanceof java.util.concurrent.CompletionException ce && ce.getCause() != null
                ? ce.getCause() : m.error();
            String why = "the approval requests could not be stored: " + cause.getClass().getSimpleName();
            trajectory.log(EventType.ERROR, Map.of("step", "approval", "cause", why));
            return reporting(s, SessionStatus.FAILED, "approval: " + why);
          }
          List<Action> pending = new ArrayList<>();
          for (var row : rows) {
            Action a = row.action();
            trajectory.as("approval").log(EventType.APPROVAL_REQUESTED, Map.of(
                "actionId", a.actionId(), "actionType", a.actionType(), "recipientRole", a.recipientRole(),
                "findingIds", a.findingIds(), "draft", a.draft()));
            pending.add(a);
          }
          return reporting(s.withActions(pending), SessionStatus.COMPLETED, null);
        })
        .onMessage(HandOffTimedOut.class, m -> {
          // FR-23: no hang. Requests stored after this belong to a FAILED packet; the FR-25 sweep withdraws them.
          String why = "the approval requests were not stored within " + settings.executionTimeout();
          trajectory.log(EventType.ERROR, Map.of("step", "approval", "cause", why));
          return reporting(s, SessionStatus.FAILED, "approval: " + why);
        })
        .build();
  }

  private Behavior<Command> approving(State s, int index) {
    if (index >= s.actions().size()) {
      return reporting(s, SessionStatus.COMPLETED, null);
    }
    Action pending = s.actions().get(index).withStatus(ActionStatus.PENDING_APPROVAL, null);
    State withPending = replaceAction(s, index, pending);
    Set<String> listed = plugin.actionsRequiringApproval().stream().map(ActionType::id).collect(Collectors.toSet());
    approvals.tell(new ApprovalActor.RequestApproval(
        packet.packetId(), pending, listed, trajectory.as("approval"), decisionAdapter));
    timers.startSingleTimer(pending.actionId(), new ApprovalTimedOut(pending.actionId()), settings.approvalTimeout());
    return Behaviors.receive(Command.class)
        .onMessage(Decided.class, m -> m.decision().actionId().equals(pending.actionId()), m -> {
          timers.cancel(pending.actionId());
          var d = m.decision();
          ActionStatus status = switch (d.outcome()) {
            case APPROVED -> ActionStatus.APPROVED;
            case REJECTED -> ActionStatus.REJECTED;
            case NO_DECISION -> ActionStatus.PENDING_APPROVAL;
            case ESCALATED -> ActionStatus.ESCALATED;
          };
          Action decided = pending.withStatus(status, d.decidedBy());
          if (d.editedDraft() != null) {
            decided = decided.withDraft(d.editedDraft());  // FR-19: the executed draft is the last logged one
          }
          State next = replaceAction(withPending, index, decided);
          // NFR-01: the only way to the executor is an APPROVED decision for this action, of a listed type.
          if (d.outcome() == ApprovalActor.ApprovalDecision.Outcome.APPROVED && listed.contains(decided.actionType())) {
            return confirming(next, index, decided);
          }
          return approving(next, index + 1);
        })
        .onMessage(ApprovalTimedOut.class, m -> m.actionId().equals(pending.actionId()), m -> {
          approvals.tell(new ApprovalActor.Cancel(pending.actionId(), "no decision within " + settings.approvalTimeout(),
              decisionAdapter));
          trajectory.log(EventType.ERROR, Map.of(
              "step", "approval", "actionId", pending.actionId(),
              "cause", "no decision within " + settings.approvalTimeout() + "; the action is not approved"));
          return approving(withPending, index + 1);
        })
        .build();
  }

  /**
   * NFR-01, FR-16, FR-21: an approved action runs only once its APPROVED decision is in the audit log. The approval
   * actor logs the decision before it answers, so this flush is queued behind that event.
   */
  private Behavior<Command> confirming(State s, int index, Action approved) {
    ctx.askWithStatus(Done.class, logger, FLUSH_TIMEOUT, TrajectoryLogger.Flush::new,
        (done, err) -> new AuditConfirmed(approved.actionId(), err));
    return Behaviors.receive(Command.class)
        .onMessage(AuditConfirmed.class, m -> m.actionId().equals(approved.actionId()), m -> {
          if (m.error() != null) {
            // The action stays APPROVED and never runs; the session ends FAILED (its audit log is incomplete).
            trajectory.log(EventType.ERROR, Map.of("step", "execution", "actionId", approved.actionId(),
                "cause", "the approval could not be confirmed in the audit log, so the action did not run"));
            return approving(s, index + 1);
          }
          return executing(s, index, approved);
        })
        .build();
  }

  /** FR-18: runs one APPROVED action on the blocking dispatcher, then moves on to the next action. */
  private Behavior<Command> executing(State s, int index, Action approved) {
    // Set when the deadline passes: an execution still queued on the blocking dispatcher then never starts,
    // so no outbox file appears that the trajectory doesn't record.
    var cancelled = new java.util.concurrent.atomic.AtomicBoolean();
    ctx.pipeToSelf(
        CompletableFuture.supplyAsync(() -> {
          if (cancelled.get()) {
            throw new java.util.concurrent.CancellationException("execution deadline passed before it started");
          }
          try {
            return org.enrollcheck.core.action.ExecutionGate.execute(deps.executor(), orgId, sessionId,
                packet.packetId(), approved, listedTypes());
          } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
          }
        }, blocking),
        (ref, err) -> new Executed(approved.actionId(), ref, err));
    String timerKey = "execution-" + approved.actionId();
    timers.startSingleTimer(timerKey, new ExecutionTimedOut(approved.actionId()), settings.executionTimeout());
    return Behaviors.receive(Command.class)
        .onMessage(ExecutionTimedOut.class, m -> m.actionId().equals(approved.actionId()), m -> {
          // FR-23: no hang. The action stays APPROVED (it was approved, but we can't say it ran).
          cancelled.set(true);
          trajectory.log(EventType.ERROR, Map.of("step", "execution", "actionId", approved.actionId(),
              "cause", "the executor did not finish within " + settings.executionTimeout() + "; if it had not "
                  + "started it never will, and if it was already writing, its outbox file may still appear"));
          return approving(s, index + 1);
        })
        .onMessage(Executed.class, m -> m.actionId().equals(approved.actionId()), m -> {
          timers.cancel(timerKey);
          if (m.error() != null) {
            // The action stays APPROVED, not EXECUTED; the session still completes.
            trajectory.log(EventType.ERROR, Map.of(
                "step", "execution", "actionId", approved.actionId(), "cause", String.valueOf(m.error())));
            return approving(s, index + 1);
          }
          trajectory.as("executor").log(EventType.ACTION_EXECUTED, Map.of(
              "actionId", approved.actionId(), "actionType", approved.actionType(),
              "outboxFile", m.outboxRef(), "approvedBy", String.valueOf(approved.decidedBy())));
          return approving(replaceAction(s, index, approved.executed(m.outboxRef())), index + 1);
        })
        .build();
  }

  private Set<String> listedTypes() {
    return plugin.actionsRequiringApproval().stream().map(ActionType::id).collect(Collectors.toUnmodifiableSet());
  }

  private static State replaceAction(State s, int index, Action a) {
    List<Action> list = new ArrayList<>(s.actions());
    list.set(index, a);
    return s.withActions(list);
  }

  private Behavior<Command> failed(State s0, StepFailed m) {
    // FR-14: a finding the Judge rejected and the Reviewer never got to revise goes to the human as
    // UNVERIFIED, with a final verdict; it is not left looking like a withdrawal.
    List<Finding> closed = new ArrayList<>();
    for (Finding f : s0.findings()) {
      if (f.status() == FindingStatus.REJECTED && openRejections.contains(f.findingId())) {
        Finding u = f.withVerdict(FindingStatus.UNVERIFIED,
            "not revised: the session stopped at " + m.step() + "; second check: " + f.verdictReason());
        logFinalVerdict(u, "REJECTED", "session", null);
        closed.add(u);
      }
    }
    openRejections.clear();
    State s = closed.isEmpty() ? s0 : s0.withFindings(merge(s0.findings(), closed));
    // Stop the workers now, so a late LLM answer can't start another paid call or log after the ERROR.
    ctx.stop(reviewer);
    ctx.stop(judge);
    Throwable cause = m.cause();
    if (cause instanceof ReviewFailure rf) {
      State withUsage = s.plusUsage(rf.usage());
      if (rf.kind() == ReviewFailure.Kind.BUDGET_EXCEEDED) {
        return reporting(withUsage, SessionStatus.BUDGET_EXCEEDED, m.step() + ": " + rf.getMessage());
      }
      trajectory.log(EventType.ERROR, Map.of("step", m.step(), "cause", rf.getMessage()));
      return reporting(withUsage, SessionStatus.FAILED, m.step() + ": " + rf.getMessage());
    }
    String why = cause instanceof TimeoutException
        ? "no reply within the ask timeout (" + cause.getMessage() + ")" : String.valueOf(cause);
    trajectory.log(EventType.ERROR, Map.of("step", m.step(), "cause", why));
    return reporting(s, SessionStatus.FAILED, m.step() + ": " + why);
  }

  private Behavior<Command> reporting(State s, SessionStatus status, String error) {
    ReviewReport report = new ReviewReport(
        sessionId, packet.packetId(), plugin.id(), status, error, deps.llm().model(), startedAt,
        deps.clock().instant(), s.findings(), s.actions(), counts(s), s.usage(), auditLocation);
    ctx.pipeToSelf(
        CompletableFuture.supplyAsync(() -> {
          try {
            return deps.reports().write(orgId, report);
          } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
          }
        }, blocking),
        (location, err) -> new ReportWritten(report, location, err));
    return Behaviors.receive(Command.class)
        .onMessage(ReportWritten.class, m -> {
          Map<String, Object> payload = new LinkedHashMap<>();
          payload.put("status", m.report().status().name());
          payload.put("counts", m.report().counts());
          payload.put("usage", m.report().usage());
          if (m.error() != null) {
            payload.put("reportError", String.valueOf(m.error()));
          } else {
            payload.put("reportFile", m.location());
          }
          trajectory.log(EventType.SESSION_COMPLETED, payload);
          ctx.askWithStatus(Done.class, logger, FLUSH_TIMEOUT, TrajectoryLogger.Flush::new,
              (done, err) -> new Flushed(m.report(), err));
          return Behaviors.receive(Command.class)
              .onMessage(Flushed.class, f -> {
                // FR-21: a session whose audit log couldn't be fully written never reports success.
                ReviewReport r = f.report();
                if (f.auditError() == null || r.status() == SessionStatus.FAILED) {
                  replyTo.tell(new Finished(sessionId, r));
                  return Behaviors.stopped();
                }
                ReviewReport failed = new ReviewReport(r.sessionId(), r.packetId(), r.pluginId(),
                    SessionStatus.FAILED, "audit: " + f.auditError().getMessage(), r.model(), r.startedAt(),
                    r.finishedAt(), r.findings(), r.actions(), r.counts(), r.usage(), r.trajectoryPath());
                // FR-22: the written report says FAILED too, not the status it was first written with.
                ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> {
                  try {
                    return deps.reports().write(orgId, failed);
                  } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                  }
                }, blocking), (location, err) -> new FinalReport(failed));
                return Behaviors.receive(Command.class)
                    .onMessage(FinalReport.class, fr -> {
                      replyTo.tell(new Finished(sessionId, fr.report()));
                      return Behaviors.stopped();
                    })
                    .onAnyMessage(other -> Behaviors.same())
                    .build();
              })
              .onAnyMessage(other -> Behaviors.same())
              .build();
        })
        .onAnyMessage(other -> Behaviors.same())
        .build();
  }

  private static Map<String, Integer> counts(State s) {
    Map<String, Integer> out = new LinkedHashMap<>();
    Map<FindingType, Integer> byType = new EnumMap<>(FindingType.class);
    for (Finding f : s.findings()) {
      byType.merge(f.type(), 1, Integer::sum);
    }
    byType.forEach((t, n) -> out.put(t.name(), n));
    out.put("findings", s.findings().size());
    out.put("verified", (int) s.findings().stream().filter(f -> f.status() == FindingStatus.VERIFIED).count());
    out.put("unverified", (int) s.findings().stream().filter(f -> f.status() == FindingStatus.UNVERIFIED).count());
    out.put("rejected", (int) s.findings().stream().filter(f -> f.status() == FindingStatus.REJECTED).count());
    out.put("actions", s.actions().size());
    return out;
  }
}
