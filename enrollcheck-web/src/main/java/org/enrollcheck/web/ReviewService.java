package org.enrollcheck.web;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.Props;
import akka.actor.typed.javadsl.AskPattern;
import akka.actor.typed.javadsl.Behaviors;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.actors.ReviewSystem;
import org.enrollcheck.core.actors.SessionDeps;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.llm.LlmClients;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.llm.RetryingLlmClient;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Hosts the review system (D8: single-node cluster, Supervisor as cluster singleton) inside the web app, and
 * submits packets to it with AskPattern from outside the actors. Nothing here blocks: a submission returns a
 * CompletionStage that completes when the session's report is ready.
 *
 * <p>Retrieval uses the knowledge backend (memory or Neo4j) with the organization's policy snapshot (KL-03). Each
 * session writes its audit log to the audit store and approved emails to
 * the outbox store, under the packet's organization (TI-01, TI-05, DS-02).
 *
 * <p>Approval mode (DR-11, review finding 17): the Spring constructor and the test constructor that takes an {@link
 * org.enrollcheck.core.approval.ApprovalStore} run HAND_OFF: a review stores its document requests and ends, and the
 * durable ApprovalActor (the "approvals" singleton) owns them; decisions go through {@link #decide}. The test
 * constructors that take an {@link Approver} keep WAIT mode, where the session asks that approver and waits.
 */
@Component
public class ReviewService implements DisposableBean {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ReviewService.class);

  /** Why a review didn't start when its organization's knowledge or the shared regulations couldn't be read. */
  static final String KNOWLEDGE_UNAVAILABLE = "the organization's knowledge could not be loaded";
  static final String NOT_INGESTED = "the checklist's shared regulations are not in the knowledge store; run the "
      + "ingest command for it";

  private final PluginRegistry registry;
  private final EnrollCheckSettings settings;
  private final Config config;
  private final ReviewSystem system;
  private final Approver approver;
  private final KnowledgeBackend knowledge;
  private final org.enrollcheck.core.store.PolicyStore policies;
  /** Hand-off mode: the approval store requests are written to; null in wait mode. */
  private final org.enrollcheck.core.approval.ApprovalStore approvals;
  private final Clock clock;
  /** The platform default model's client (LM-02). */
  private final LlmClient platformClient;
  /** Organizations' own connections (LM-03); null in tests that don't use them. */
  private final org.enrollcheck.core.llm.ModelResolver models;

  /**
   * Production (hand-off): decisions come from signed-in people through {@link #decide} (FR-16, UI-08); {@code
   * listener} hears every stored change of a request. {@code llm}: a client bean, if one exists (only tests define
   * one); otherwise the client {@code enrollcheck.web.llm} names.
   */
  @Autowired
  public ReviewService(WebSettings web, WebApprover listener, org.enrollcheck.core.store.AuditStore audit,
      org.enrollcheck.core.store.OutboxStore outbox, org.enrollcheck.core.approval.ApprovalStore approvals,
      KnowledgeBackend knowledge, org.enrollcheck.core.store.PolicyStore policies,
      org.enrollcheck.core.llm.ModelResolver models,
      org.springframework.beans.factory.ObjectProvider<LlmClient> llm) {
    this(web, PluginRegistry.fromClasspath(), llm.getIfAvailable(), null, audit, outbox, knowledge, policies,
        approvals, listener, models);
  }

  /** For tests, hand-off mode on shared in-memory stores (a simulated restart keeps both). */
  ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, org.enrollcheck.core.store.InMemoryPacketData data,
      org.enrollcheck.core.approval.ApprovalStore approvals, org.enrollcheck.core.approval.ApprovalListener listener) {
    this(web, registry, llm, null, data, data, KnowledgeBackend.memory(),
        new org.enrollcheck.core.store.InMemoryPolicyData(), approvals, listener, null);
  }

  /** For tests: a given LLM client (null: from {@code enrollcheck.web.llm}) and approver, with in-memory stores. */
  ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, Approver approver) {
    this(web, registry, llm, approver, new org.enrollcheck.core.store.InMemoryPacketData());
  }

  /** For tests that share one in-memory store between several services (a simulated restart). */
  ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, Approver approver,
      org.enrollcheck.core.store.InMemoryPacketData data) {
    this(web, registry, llm, approver, data, data);
  }

  /** Wait mode: {@code approver} decides while the session waits (the CLI's way; tests). */
  ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, Approver approver,
      org.enrollcheck.core.store.AuditStore audit, org.enrollcheck.core.store.OutboxStore outbox) {
    this(web, registry, llm, approver, audit, outbox, KnowledgeBackend.memory(),
        new org.enrollcheck.core.store.InMemoryPolicyData());
  }

  /** For tests: a given policy store (for example one that fails), with in-memory knowledge. */
  ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, Approver approver,
      org.enrollcheck.core.store.InMemoryPacketData data, org.enrollcheck.core.store.PolicyStore policies) {
    this(web, registry, llm, approver, data, data, KnowledgeBackend.memory(), policies);
  }

  /** Wait mode with a given knowledge backend and policy store. */
  ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, Approver approver,
      org.enrollcheck.core.store.AuditStore audit, org.enrollcheck.core.store.OutboxStore outbox,
      KnowledgeBackend knowledge, org.enrollcheck.core.store.PolicyStore policies) {
    this(web, registry, llm, approver, audit, outbox, knowledge, policies, null, null, null);
  }

  private ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, Approver approver,
      org.enrollcheck.core.store.AuditStore audit, org.enrollcheck.core.store.OutboxStore outbox,
      KnowledgeBackend knowledge, org.enrollcheck.core.store.PolicyStore policies,
      org.enrollcheck.core.approval.ApprovalStore approvals, org.enrollcheck.core.approval.ApprovalListener listener,
      org.enrollcheck.core.llm.ModelResolver models) {
    this.knowledge = knowledge;
    this.policies = policies;
    this.models = models;
    // Sessions write their audit log, report and outbox through the stores, never to files (DS-07).
    // DR-06: Spring drives the shutdown order (PacketService refuses new reviews and marks running ones Failed, then
    // destroy() below stops the actor system). Akka's own JVM hook would race with Spring's on SIGTERM.
    Config config = ConfigFactory.parseString("akka.coordinated-shutdown.run-by-jvm-shutdown-hook = off")
        .withFallback(ConfigFactory.load());
    // In hand-off mode the wait-mode approver is never asked; it is there only because the supervisor always has one.
    this.approver = approver != null ? approver : new org.enrollcheck.core.approval.AutoRejectApprover();
    this.approvals = approvals;
    this.registry = registry;
    this.settings = EnrollCheckSettings.from(config);
    this.config = config;
    LlmClient client = llm != null ? llm : client(web.llm(), settings);
    this.platformClient = client;
    Clock clock = Clock.systemUTC();
    this.clock = clock;
    // The web app records the report itself when the review ends (PacketService), so the report sink only names it.
    var executor = new org.enrollcheck.core.store.OutboxStoreExecutor(outbox, clock);
    var deps = new SessionDeps(client, client, knowledge.stores(), settings, clock, Duration.ofMillis(200),
        SessionDeps.realJudge(client, settings, Duration.ofMillis(200)), executor, audit,
        (orgId, report) -> "report:" + report.sessionId());
    org.enrollcheck.core.actors.ApprovalDeps approvalDeps = null;
    if (approvals != null) {
      approvalDeps = org.enrollcheck.core.actors.ApprovalDeps.handOff(approvals, audit, executor, listener, registry,
          clock, settings);
    }
    this.system = ReviewSystem.start("enrollcheck-web", config, registry, deps, this.approver, approvalDeps);
  }

  /** Null when the organization uses the platform default for both roles; each role falls back on its own. */
  private ReviewSupervisor.Models organizationModels(org.enrollcheck.core.store.OrgId orgId) {
    if (models == null) {
      return null;
    }
    var own = models.forOrg(orgId);
    if (!own.any()) {
      return null;
    }
    return new ReviewSupervisor.Models(own.reviewer().orElse(platformClient), own.judge().orElse(platformClient));
  }

  private static LlmClient client(String choice, EnrollCheckSettings settings) {
    return switch (choice) {
      case "fake" -> new OfflineLlmClient();
      case "claude" -> {
        String key = System.getenv("ANTHROPIC_API_KEY");
        if (key == null || key.isBlank()) {
          throw new IllegalStateException(
              "enrollcheck.web.llm=claude needs ANTHROPIC_API_KEY in the environment; use fake to run offline");
        }
        yield new RetryingLlmClient(
            LlmClients.create(settings.defaultConnection(), settings.requestTimeout()),
            settings.maxAttempts(), settings.retryBaseDelay());
      }
      default -> throw new IllegalStateException("enrollcheck.web.llm must be fake or claude, not " + choice);
    };
  }

  public PluginRegistry registry() {
    return registry;
  }

  public EnrollCheckSettings settings() {
    return settings;
  }

  /** DR-12, KL-03: the organization knowledge settings ({@code enrollcheck.knowledge}). */
  public org.enrollcheck.core.config.KnowledgeSettings knowledgeSettings() {
    return org.enrollcheck.core.config.KnowledgeSettings.from(config);
  }

  /** The actor system the reviews run in; background work such as policy indexing runs in it too. */
  public akka.actor.typed.ActorSystem<?> actorSystem() {
    return system.system();
  }

  /**
   * KL-03, review finding 2: the organization's policy snapshot for the packet's checklist, and (Neo4j) a check that
   * the checklist's shared regulations are there. Empty when the review must not start; the reason goes to the log.
   * Runs on the caller's thread, never an actor's.
   */
  private java.util.Optional<org.enrollcheck.core.knowledge.OrgKnowledge> knowledgeFor(
      org.enrollcheck.core.store.OrgId orgId, Packet packet) {
    try {
      var plugin = registry.find(packet.pluginId());
      if (plugin.isEmpty()) {
        return java.util.Optional.of(org.enrollcheck.core.knowledge.OrgKnowledge.NONE); // the supervisor rejects it
      }
      if (!knowledge.ingest().apply(plugin.get()).ingested()) {
        log.warn("Review of {} not started: {} ({})", packet.packetId(), NOT_INGESTED, plugin.get().id());
        return java.util.Optional.empty();
      }
      return java.util.Optional.of(policies.snapshot(orgId, plugin.get().id()));
    } catch (RuntimeException e) {
      log.warn("Review of {} not started: {}: {}", packet.packetId(), KNOWLEDGE_UNAVAILABLE,
          e.getClass().getSimpleName());
      return java.util.Optional.empty();
    }
  }

  /** Starts a full review (config 3). The stage completes with the report, or a rejection before any LLM call. */
  public CompletionStage<ReviewSupervisor.SubmitResult> submit(org.enrollcheck.core.store.OrgId orgId, Packet packet) {
    return submit(orgId, packet, e -> { });
  }

  /**
   * As {@link #submit(Packet)}, and {@code onEvent} is called with every audit-log event of the session as it is
   * written (UI-04). It runs on an Akka thread, so it must not block. The listener actor stops when the review ends.
   * The organization's policy snapshot is read here; without organization requirement changes.
   */
  public CompletionStage<ReviewSupervisor.SubmitResult> submit(org.enrollcheck.core.store.OrgId orgId, Packet packet,
      Consumer<TrajectoryEvent> onEvent) {
    var snapshot = knowledgeFor(orgId, packet);
    if (snapshot.isEmpty()) {
      // Answered like a rejection, so the packet ends Failed with "The review could not start. Try again."
      return CompletableFuture.completedFuture(new ReviewSupervisor.Rejected(KNOWLEDGE_UNAVAILABLE));
    }
    return start(orgId, packet, new org.enrollcheck.core.store.ReviewSnapshot(snapshot.get(),
        org.enrollcheck.core.requirements.OrgRequirements.NONE), onEvent);
  }

  /**
   * As above, with the organization's snapshot the caller read before it created the packet (DECISIONS "Lines S and
   * R": policies and requirement changes together, KL-03..KL-05). Only the shared regulations are checked here.
   */
  public CompletionStage<ReviewSupervisor.SubmitResult> submit(org.enrollcheck.core.store.OrgId orgId, Packet packet,
      org.enrollcheck.core.store.ReviewSnapshot snapshot, Consumer<TrajectoryEvent> onEvent) {
    if (!sharedRegulationsReady(packet)) {
      return CompletableFuture.completedFuture(new ReviewSupervisor.Rejected(KNOWLEDGE_UNAVAILABLE));
    }
    return start(orgId, packet, snapshot, onEvent);
  }

  /** Review finding 13: (Neo4j) the checklist's shared regulations must be ingested; the reason goes to the log. */
  private boolean sharedRegulationsReady(Packet packet) {
    try {
      var plugin = registry.find(packet.pluginId());
      if (plugin.isPresent() && !knowledge.ingest().apply(plugin.get()).ingested()) {
        log.warn("Review of {} not started: {} ({})", packet.packetId(), NOT_INGESTED, plugin.get().id());
        return false;
      }
      return true;
    } catch (RuntimeException e) {
      log.warn("Review of {} not started: {}: {}", packet.packetId(), KNOWLEDGE_UNAVAILABLE,
          e.getClass().getSimpleName());
      return false;
    }
  }

  private CompletionStage<ReviewSupervisor.SubmitResult> start(org.enrollcheck.core.store.OrgId orgId, Packet packet,
      org.enrollcheck.core.store.ReviewSnapshot snapshot, Consumer<TrajectoryEvent> onEvent) {
    // LM-03, LM-09: the organization's own models, resolved here (store and DNS reads stay off the actors).
    ReviewSupervisor.Models orgModels;
    try {
      orgModels = organizationModels(orgId);
    } catch (RuntimeException e) {
      log.warn("The review of {} can't use its organization's model connection: {}", packet.packetId(),
          e.getMessage());
      return CompletableFuture.failedFuture(e);
    }
    var adapter = new CompletableFuture<ActorRef<TrajectoryEvent>>();
    ActorRef<Progress> listener = system.system().systemActorOf(progress(onEvent, adapter),
        "progress-" + UUID.randomUUID(), Props.empty());
    ActorRef<TrajectoryEvent> events;
    try {
      // The adapter is made in the listener's setup; this waits on the web thread, never an actor thread.
      events = adapter.get(10, TimeUnit.SECONDS);
    } catch (Exception e) {
      listener.tell(new Progress.Stop());
      return CompletableFuture.failedFuture(e);
    }
    return AskPattern.<ReviewSupervisor.Command, ReviewSupervisor.SubmitResult>ask(system.supervisor(),
            replyTo -> ReviewSupervisor.SubmitPacket.of(orgId, packet, ReviewConfig.FULL, replyTo)
                .withProgress(events).withKnowledge(snapshot.knowledge()).withRequirements(snapshot.requirements())
                .withModels(orgModels),
            reviewWait(packet), system.system().scheduler())
        .whenComplete((r, e) -> listener.tell(new Progress.Stop()));
  }

  /** The progress listener's protocol: an audit-log event from the session, or the end of the review. */
  sealed interface Progress {
    record Event(TrajectoryEvent event) implements Progress {}

    record Stop() implements Progress {}
  }

  private static Behavior<Progress> progress(Consumer<TrajectoryEvent> onEvent,
      CompletableFuture<ActorRef<TrajectoryEvent>> adapter) {
    return Behaviors.setup(ctx -> {
      adapter.complete(ctx.messageAdapter(TrajectoryEvent.class, Progress.Event::new));
      return Behaviors.receive(Progress.class)
          .onMessage(Progress.Event.class, m -> {
            onEvent.accept(m.event());
            return Behaviors.same();
          })
          .onMessage(Progress.Stop.class, m -> Behaviors.stopped())
          .build();
    });
  }

  /** Every step's timeout, the revision rounds and one approval wait per action type, plus a margin. */
  private Duration reviewWait(Packet packet) {
    int rounds = settings.maxReviseRounds();
    int approvals = registry.find(packet.pluginId()).map(p -> p.actionsRequiringApproval().size()).orElse(0);
    return settings.retrieverTimeout().plus(settings.reviewerTimeout().multipliedBy(2 + rounds))
        .plus(settings.judgeTimeout().multipliedBy(rounds + 1))
        .plus(settings.approvalTimeout().plus(settings.executionTimeout()).multipliedBy(Math.max(1, approvals)))
        .plusSeconds(30);
  }

  /** Whether reviews hand their document requests off to the durable ApprovalActor (DR-11). */
  public boolean handOff() {
    return approvals != null;
  }

  /**
   * A signed-in user's decision (FR-16), recorded by the durable ApprovalActor. The stage completes with its reply,
   * or fails with a timeout after {@code timeouts.decision}: the decision may or may not have been saved then. A
   * decision whose deadline passed before the actor started writing it is never applied (TOO_LATE).
   */
  public CompletionStage<org.enrollcheck.core.actors.ApprovalActor.DecideReply> decide(
      org.enrollcheck.core.store.OrgId orgId, String actionId, org.enrollcheck.core.approval.Decision decision,
      org.enrollcheck.core.store.Role role) {
    var ref = system.approvals();
    if (ref.isEmpty()) {
      return CompletableFuture.completedFuture(new org.enrollcheck.core.actors.ApprovalActor.Refused(
          org.enrollcheck.core.actors.ApprovalActor.Refusal.NOT_FOUND));
    }
    Duration wait = settings.decisionTimeout();
    java.time.Instant deadline = clock.instant().plus(wait);
    return AskPattern.<org.enrollcheck.core.actors.ApprovalActor.Command,
            org.enrollcheck.core.actors.ApprovalActor.DecideReply>ask(ref.get(),
        r -> new org.enrollcheck.core.actors.ApprovalActor.Decide(orgId, actionId, decision, role, deadline, r), wait,
        system.system().scheduler());
  }

  /** Wakes the ApprovalActor for requests stored outside a review (startup reconcile). */
  public void open(org.enrollcheck.core.store.OrgId orgId, java.util.List<String> actionIds) {
    system.approvals().ifPresent(a -> a.tell(new org.enrollcheck.core.actors.ApprovalActor.Open(orgId, actionIds)));
  }

  /**
   * DR-16: stops the organization's running and queued reviews and drops its approval requests' timers. The stage
   * completes once both actors have done so, or fails after {@code wait}.
   */
  public CompletionStage<Void> stopOrganization(org.enrollcheck.core.store.OrgId orgId, Duration wait) {
    var sessions = AskPattern.<ReviewSupervisor.Command, Integer>ask(system.supervisor(),
        r -> new ReviewSupervisor.StopOrganization(orgId, r), wait, system.system().scheduler());
    CompletionStage<?> timers = system.approvals().<CompletionStage<?>>map(a ->
        AskPattern.<org.enrollcheck.core.actors.ApprovalActor.Command, akka.Done>ask(a,
            r -> new org.enrollcheck.core.actors.ApprovalActor.ForgetOrganization(orgId, r), wait,
            system.system().scheduler()))
        .orElse(CompletableFuture.completedFuture(null));
    return sessions.thenCombine(timers, (s, t) -> (Void) null);
  }

  /** DR-06: whether Akka runs its own JVM shutdown hook (it must not; Spring's hook drives the order). */
  boolean akkaShutdownHookEnabled() {
    return system.system().settings().config().getBoolean("akka.coordinated-shutdown.run-by-jvm-shutdown-hook");
  }

  /** DR-06: from now on new reviews are refused; running ones go on until the system stops. */
  public void stopAccepting() {
    try {
      system.stopAccepting(Duration.ofSeconds(5));
    } catch (Exception e) {
      // The system is already stopping; it takes no new reviews either way.
    }
  }

  @Override
  public void destroy() throws Exception {
    system.shutdown(Duration.ofSeconds(30));
  }
}
