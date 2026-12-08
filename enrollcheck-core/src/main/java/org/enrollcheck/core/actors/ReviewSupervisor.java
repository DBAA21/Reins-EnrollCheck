package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.plugin.ScopedPlugin;

/**
 * Long-lived entry point: picks the plugin by the packet's pluginId (FR-02), rejects documents whose
 * type the plugin doesn't define (FR-01), spawns one SessionActor
 * per packet (FR-06), at most {@code sessions.max-concurrent} at a time with the rest queued in order
 * (FR-07), watches it, and answers the caller. If a session stops without a report, the
 * caller still gets an answer, so nothing hangs. (Runs on a plain ActorSystem in M1; the cluster
 * singleton wrap arrives in M3, D8.)
 */
public final class ReviewSupervisor {

  public sealed interface Command {}

  /** {@code config}: which evaluation configuration to run (SPEC section 9); FULL by default. */
  /**
   * {@code progress}, if not null, is told every trajectory event of the session as it is written: what a live
   * progress view needs (UI-04). It is fire-and-forget; a slow listener never holds the session up.
   */
  /**
   * {@code orgId}: the organization the packet belongs to (TI-01); the web app takes it from the session (TI-02).
   * {@code knowledge}: the organization's policy passages for this packet's plugin, taken at submit (KL-03); the
   * session sees this snapshot only. {@link OrgKnowledge#NONE} for tools without organizations and for reviews without
   * policies. A snapshot of another organization or plugin is rejected before the session starts.
   * {@code models}: the organization's own clients (LM-03, LM-09), resolved by the caller before it sends this
   * message (never in the actor: it reads the store); null for the platform default.
   * {@code requirements}: the organization's requirement changes for this packet's plugin (KL-04, KL-05), read with
   * {@code knowledge} at submit; {@link OrgRequirements#NONE} without changes. A snapshot of another organization or
   * plugin, or one citing a policy passage that is not in {@code knowledge}, is rejected before the session starts.
   *
   * <p>Build it with {@link #of} and the {@code with...} methods rather than more positional constructors.
   */
  public record SubmitPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet,
      org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo,
      ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress, OrgKnowledge knowledge, Models models,
      OrgRequirements requirements)
      implements Command {
    public SubmitPacket {
      java.util.Objects.requireNonNull(orgId, "orgId");
      java.util.Objects.requireNonNull(knowledge, "knowledge");
      java.util.Objects.requireNonNull(requirements, "requirements");
    }

    /** A packet of {@code orgId}: no live progress, no organization knowledge or requirements, default models. */
    public static SubmitPacket of(org.enrollcheck.core.store.OrgId orgId, Packet packet,
        org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo) {
      return new SubmitPacket(orgId, packet, config, replyTo, null, OrgKnowledge.NONE, null, OrgRequirements.NONE);
    }

    /** With every audit-log event told to {@code listener} as it is written (UI-04); null for none. */
    public SubmitPacket withProgress(ActorRef<org.enrollcheck.core.model.TrajectoryEvent> listener) {
      return new SubmitPacket(orgId, packet, config, replyTo, listener, knowledge, models, requirements);
    }

    /** With the organization's policy snapshot (KL-03). */
    public SubmitPacket withKnowledge(OrgKnowledge snapshot) {
      return new SubmitPacket(orgId, packet, config, replyTo, progress, snapshot, models, requirements);
    }

    /** With the organization's requirement changes (KL-04, KL-05). */
    public SubmitPacket withRequirements(OrgRequirements snapshot) {
      return new SubmitPacket(orgId, packet, config, replyTo, progress, knowledge, models, snapshot);
    }

    /** With the organization's own models (LM-03); null for the platform default. */
    public SubmitPacket withModels(Models clients) {
      return new SubmitPacket(orgId, packet, config, replyTo, progress, knowledge, clients, requirements);
    }

    /** With organization knowledge and models, without requirement changes. */
    public SubmitPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet,
        org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo,
        ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress, OrgKnowledge knowledge, Models models) {
      this(orgId, packet, config, replyTo, progress, knowledge, models, OrgRequirements.NONE);
    }

    /** Without organization knowledge, on the platform default models. */
    public SubmitPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet,
        org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo,
        ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress) {
      this(orgId, packet, config, replyTo, progress, OrgKnowledge.NONE, (Models) null);
    }

    /** With organization knowledge, on the platform default models. */
    public SubmitPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet,
        org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo,
        ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress, OrgKnowledge knowledge) {
      this(orgId, packet, config, replyTo, progress, knowledge, (Models) null);
    }

    /** With the organization's own models, without organization knowledge. */
    public SubmitPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet,
        org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo,
        ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress, Models models) {
      this(orgId, packet, config, replyTo, progress, OrgKnowledge.NONE, models);
    }

    /** For tools without organizations: the CLI, the evaluation harness, tests. */
    public SubmitPacket(Packet packet, org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo,
        ActorRef<org.enrollcheck.core.model.TrajectoryEvent> progress) {
      this(org.enrollcheck.core.store.OrgId.DEVELOPER, packet, config, replyTo, progress);
    }

    public SubmitPacket(Packet packet, org.enrollcheck.core.model.ReviewConfig config, ActorRef<SubmitResult> replyTo) {
      this(packet, config, replyTo, null);
    }

    public SubmitPacket(Packet packet, ActorRef<SubmitResult> replyTo) {
      this(packet, org.enrollcheck.core.model.ReviewConfig.FULL, replyTo);
    }
  }

  /** The clients one session uses for the Reviewer and the Judge (LM-03). */
  public record Models(org.enrollcheck.core.llm.LlmClient reviewer, org.enrollcheck.core.llm.LlmClient judge) {
    public Models {
      java.util.Objects.requireNonNull(reviewer, "reviewer");
      java.util.Objects.requireNonNull(judge, "judge");
    }
  }

  /**
   * DR-06: the server is shutting down. From now on every new packet is answered {@link Rejected} with
   * {@link #SHUTTING_DOWN}, and so are packets still queued that never started; running sessions go on until the
   * system stops. Answered once the supervisor has switched.
   */
  public record StopAccepting(ActorRef<akka.Done> replyTo) implements Command {}

  /** What a packet submitted during shutdown is told. */
  public static final String SHUTTING_DOWN = "The server is shutting down. Try again in a minute.";

  /**
   * DR-16: the organization is being deleted. Its queued packets are answered {@link Rejected} with {@link
   * #ORGANIZATION_DELETED}, its running sessions are stopped (their callers get the same answer), and later packets of
   * it are refused. Answered with the number of sessions stopped once every one of them has terminated (so none of
   * them writes afterwards from the actor); the caller bounds the wait with its ask timeout.
   */
  public record StopOrganization(org.enrollcheck.core.store.OrgId orgId, ActorRef<Integer> replyTo)
      implements Command {}

  /** What a packet of an organization that is being deleted is told. */
  public static final String ORGANIZATION_DELETED = "The organization is being deleted.";

  /** How many sessions are running. For tests and monitoring. */
  public record ActiveSessions(ActorRef<Integer> replyTo) implements Command {}

  private record SessionFinished(SessionActor.Finished finished) implements Command {}

  private record SessionEnded(String sessionId) implements Command {}

  /** A StopOrganization caller and the sessions it still waits for (mutable set, actor-local). */
  private record StopWaiting(java.util.Set<String> remaining, int count, ActorRef<Integer> replyTo) {}

  public sealed interface SubmitResult {}

  public record ReviewDone(ReviewReport report) implements SubmitResult {}

  public record Rejected(String reason) implements SubmitResult {}

  public static Behavior<Command> create(PluginRegistry registry, SessionDeps deps, Approver approver) {
    return create(registry, deps, approver, null, null);
  }

  /**
   * With hand-off mode (DR-11) when {@code approvalDeps} says HAND_OFF: FULL sessions store their approval requests
   * and end, and a COMPLETED session's pending requests are announced to {@code durableApprovals} ({@link
   * ApprovalActor.Open}) before its caller is answered. Null {@code approvalDeps}, or WAIT: as {@link #create(
   * PluginRegistry, SessionDeps, Approver)}.
   */
  public static Behavior<Command> create(PluginRegistry registry, SessionDeps deps, Approver approver,
      ApprovalDeps approvalDeps, ActorRef<ApprovalActor.Command> durableApprovals) {
    boolean handOff = approvalDeps != null && approvalDeps.handOff();
    if (handOff) {
      java.util.Objects.requireNonNull(durableApprovals, "durableApprovals");
    }
    return Behaviors.setup(ctx -> {
      backstopWarning(deps.settings()).ifPresent(w -> ctx.getLog().warn(w));
      var approvals = ctx.spawn(ApprovalActor.create(approver, deps.clock(), deps.settings().approvalTiming()),
          "approvals");
      var finishedAdapter = ctx.messageAdapter(SessionActor.Finished.class, SessionFinished::new);
      return running(ctx, registry, deps, approvals, finishedAdapter, new HashMap<>(),
          handOff ? approvalDeps : null, durableApprovals);
    });
  }

  private static Behavior<Command> running(
      ActorContext<Command> ctx, PluginRegistry registry, SessionDeps deps,
      ActorRef<ApprovalActor.Command> approvals, ActorRef<SessionActor.Finished> finishedAdapter,
      Map<String, ActorRef<SubmitResult>> waiting, ApprovalDeps approvalDeps,
      ActorRef<ApprovalActor.Command> durableApprovals) {
    Map<String, org.enrollcheck.core.store.OrgId> orgs = new HashMap<>();
    // FR-07: at most max-concurrent sessions run; validated packets beyond that wait here, in order.
    int limit = Math.max(1, deps.settings().maxConcurrentSessions());
    java.util.ArrayDeque<SubmitPacket> queue = new java.util.ArrayDeque<>();
    int[] active = {0};
    boolean[] accepting = {true};
    java.util.Set<org.enrollcheck.core.store.OrgId> stopped = new java.util.HashSet<>();
    // DR-16: StopOrganization callers waiting for their stopped sessions to terminate.
    java.util.List<StopWaiting> stopWaiting = new java.util.ArrayList<>();
    Runnable drain = () -> {
      while (active[0] < limit && !queue.isEmpty()) {
        SubmitPacket next = queue.poll();
        var plugin = ScopedPlugin.of(registry.find(next.packet().pluginId()).orElseThrow(), next.orgId(),
            next.knowledge(), next.requirements());
        String sessionId = UUID.randomUUID().toString();
        var session = ctx.spawn(
            SessionActor.create(next.orgId(), sessionId, next.packet(), next.config(), plugin,
                next.models() == null ? deps : deps.withModels(next.models().reviewer(), next.models().judge()),
                approvals, finishedAdapter, next.progress(), approvalDeps),
            "session-" + sessionId);
        ctx.watchWith(session, new SessionEnded(sessionId));
        waiting.put(sessionId, next.replyTo());
        orgs.put(sessionId, next.orgId());
        active[0]++;
      }
    };
    return Behaviors.receive(Command.class)
        .onMessage(SubmitPacket.class, m -> {
          if (!accepting[0]) {
            m.replyTo().tell(new Rejected(SHUTTING_DOWN));
            return Behaviors.same();
          }
          if (stopped.contains(m.orgId())) {
            m.replyTo().tell(new Rejected(ORGANIZATION_DELETED));
            return Behaviors.same();
          }
          var plugin = registry.find(m.packet().pluginId());
          if (plugin.isEmpty()) {
            m.replyTo().tell(new Rejected("unknown pluginId '" + m.packet().pluginId()
                + "'; installed plugins: " + registry.ids()));
            return Behaviors.same();
          }
          if (!m.knowledge().fits(m.orgId(), plugin.get().id())) {
            // KL-03: never review with another organization's (or another checklist's) policies.
            m.replyTo().tell(new Rejected("the organization knowledge given is for another organization or checklist"));
            return Behaviors.same();
          }
          if (!m.requirements().fits(m.orgId(), plugin.get().id())) {
            // KL-04: never review with another organization's (or another checklist's) requirement changes.
            m.replyTo().tell(new Rejected(
                "the organization requirements given are for another organization or checklist"));
            return Behaviors.same();
          }
          var uncited = new java.util.LinkedHashSet<>(m.requirements().citedPassageIds());
          uncited.removeAll(m.knowledge().passageIds());
          if (!uncited.isEmpty()) {
            // Fails closed: a change whose policy passage is not in the snapshot (removed meanwhile) can't be cited.
            m.replyTo().tell(new Rejected("a requirement change cites a policy passage that is not in the review's "
                + "knowledge snapshot: " + uncited));
            return Behaviors.same();
          }
          var known = plugin.get().requirements().documentTypes().stream()
              .map(org.enrollcheck.api.DocumentTypeDef::id).collect(java.util.stream.Collectors.toSet());
          var unknown = m.packet().documents().stream()
              .filter(d -> !known.contains(d.declaredType()) && !d.isUntagged())
              .map(d -> d.documentId() + " has type '" + d.declaredType() + "'")
              .toList();
          if (!unknown.isEmpty()) {
            m.replyTo().tell(new Rejected("document types not defined by plugin " + plugin.get().id() + ": "
                + String.join("; ", unknown) + " (known: " + new java.util.TreeSet<>(known) + ")"));
            return Behaviors.same();
          }
          queue.add(m);
          drain.run();
          return Behaviors.same();
        })
        .onMessage(SessionFinished.class, m -> {
          var sessionOrg = orgs.remove(m.finished().sessionId());
          var report = m.finished().report();
          if (approvalDeps != null && sessionOrg != null
              && report.status() == org.enrollcheck.core.model.SessionStatus.COMPLETED) {
            var pending = report.actions().stream()
                .filter(a -> a.status() == org.enrollcheck.core.model.ActionStatus.PENDING_APPROVAL)
                .map(org.enrollcheck.core.model.Action::actionId).toList();
            if (!pending.isEmpty()) {
              // The rows are already stored by the session; this only wakes the durable ApprovalActor.
              durableApprovals.tell(new ApprovalActor.Open(sessionOrg, pending));
            }
          }
          var caller = waiting.remove(m.finished().sessionId());
          if (caller != null) {
            caller.tell(new ReviewDone(m.finished().report()));
          }
          return Behaviors.same();
        })
        .onMessage(SessionEnded.class, m -> {
          orgs.remove(m.sessionId());
          var waitingStops = stopWaiting.iterator();
          while (waitingStops.hasNext()) {
            StopWaiting w = waitingStops.next();
            if (w.remaining().remove(m.sessionId()) && w.remaining().isEmpty()) {
              w.replyTo().tell(w.count());
              waitingStops.remove();
            }
          }
          active[0]--;
          drain.run();
          var caller = waiting.remove(m.sessionId());
          if (caller != null) {
            ctx.getLog().error("session {} stopped without a report", m.sessionId());
            caller.tell(new Rejected("session " + m.sessionId() + " stopped unexpectedly; see the logs and its trajectory"));
          }
          return Behaviors.same();
        })
        .onMessage(StopAccepting.class, m -> {
          accepting[0] = false;
          for (SubmitPacket queued : queue) {
            queued.replyTo().tell(new Rejected(SHUTTING_DOWN));
          }
          queue.clear();
          m.replyTo().tell(akka.Done.getInstance());
          return Behaviors.same();
        })
        .onMessage(StopOrganization.class, m -> {
          stopped.add(m.orgId());
          var it = queue.iterator();
          while (it.hasNext()) {
            SubmitPacket queued = it.next();
            if (queued.orgId().equals(m.orgId())) {
              queued.replyTo().tell(new Rejected(ORGANIZATION_DELETED));
              it.remove();
            }
          }
          java.util.Set<String> stopping = new java.util.HashSet<>();
          for (var e : java.util.List.copyOf(orgs.entrySet())) {
            if (!e.getValue().equals(m.orgId())) {
              continue;
            }
            String sessionId = e.getKey();
            var caller = waiting.remove(sessionId);
            if (caller != null) {
              caller.tell(new Rejected(ORGANIZATION_DELETED));
            }
            var session = ctx.getChild("session-" + sessionId);
            if (session.isPresent()) {
              // SessionEnded follows; with no caller left waiting it only frees the slot.
              ctx.stop(session.get());
              stopping.add(sessionId);
            }
          }
          if (stopping.isEmpty()) {
            m.replyTo().tell(0);
          } else {
            stopWaiting.add(new StopWaiting(stopping, stopping.size(), m.replyTo()));
          }
          return Behaviors.same();
        })
        .onMessage(ActiveSessions.class, m -> {
          m.replyTo().tell(ctx.getChildren().iterator().hasNext()
              ? (int) java.util.stream.StreamSupport.stream(ctx.getChildren().spliterator(), false)
                  .filter(c -> c.path().name().startsWith("session-")).count()
              : 0);
          return Behaviors.same();
        })
        .build();
  }

  /**
   * FR-17: the session's approval backstop must be later than escalation, or an unanswered approval
   * never escalates. Returns the warning to log, if any.
   */
  static java.util.Optional<String> backstopWarning(org.enrollcheck.core.config.EnrollCheckSettings settings) {
    var escalatesAfter = settings.approvalTiming().escalatesAfter();
    if (settings.approvalTimeout().compareTo(escalatesAfter) > 0) {
      return java.util.Optional.empty();
    }
    return java.util.Optional.of("timeouts.approval (" + settings.approvalTimeout() + ") is not later than the "
        + "escalation time (" + escalatesAfter + "): an unanswered approval hits the session backstop "
        + "(PENDING_APPROVAL) before it can escalate (FR-17)");
  }

  private ReviewSupervisor() {}
}
