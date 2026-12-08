package org.enrollcheck.core.actors;

import akka.actor.typed.Behavior;
import akka.actor.typed.DispatcherSelector;
import akka.actor.typed.SupervisorStrategy;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.actor.typed.javadsl.TimerScheduler;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.files.FileStore;
import org.enrollcheck.core.offboarding.OffboardingHooks;
import org.enrollcheck.core.offboarding.OffboardingJob;
import org.enrollcheck.core.offboarding.OffboardingJob.Step;
import org.enrollcheck.core.offboarding.OffboardingSettings;
import org.enrollcheck.core.offboarding.OffboardingStore;
import org.enrollcheck.core.offboarding.OrgGraph;
import org.enrollcheck.core.store.OrgId;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/**
 * DR-16: deletes organizations in the background, one job at a time, outside any HTTP request. Domain-free.
 *
 * <p>A job's steps, in order, each one safe to run again: DRAIN (stop the organization's reviews and approval timers,
 * waiting at most {@code drainTimeout} for them; then wait, as long again at most, until no indexer holds a live
 * claim on one of its documents, else the step fails and is retried; then drop its caches), GRAPH (its nodes, in
 * batches), FILES (its folder, temporary files included), DATABASE (every row, in one transaction under the job's
 * claim, with its users' sign-in attempts and sessions; then the caches again), VERIFY (no node, file or row with its
 * id remains; graph and file leftovers are deleted again first), SETTLE (the job is parked for {@code settleDelay},
 * the longest an abandoned write may still land, then nodes and files are swept once more and checked again) and
 * DONE. The job's step is stored after each one, so a restarted actor resumes where it stopped.
 *
 * <p>Fencing, as in {@link PolicyIndexer}: every result carries the claim token, and one that isn't the current job's
 * is ignored; the store applies a write only under the current token. A step that fails, or takes longer than {@code
 * stepTimeout}, is retried after {@code retryDelay} (doubled each time); after {@code maxAttempts} failures the job
 * ends FAILED, visibly, with the organization still locked, until a platform admin asks for a retry. Errors are
 * fixed sentences, never exception text. Every blocking call runs on the blocking dispatcher (NFR-05). An unexpected
 * error restarts the actor with backoff; the job it held is claimed again once stale.
 */
public final class OffboardingActor extends AbstractBehavior<OffboardingActor.Command> {

  public sealed interface Command {}

  /** Look for work now (a deletion was requested or retried). */
  public record Wake() implements Command {}

  /** Stops the actor (server shutdown); a job it held is claimed again once stale. */
  public record Stop() implements Command {}

  private record Tick() implements Command {}

  private record Claimed(UUID epoch, Optional<OffboardingJob> job, Throwable error) implements Command {}

  private record Worked(UUID token, Step step, Map<String, Long> counts, Throwable error) implements Command {}

  private record TimedOut(UUID token, Step step) implements Command {}

  private record Recorded(UUID token, Step next, boolean applied, Throwable error) implements Command {}

  // Fixed sentences for the job's record (they reach the platform admin; no exception text, no organization data).
  static final String GRAPH_FAILED = "The knowledge graph could not be cleared.";
  static final String FILES_FAILED = "The organization's files could not be deleted.";
  static final String DATABASE_FAILED = "The organization's rows could not be deleted.";
  static final String VERIFY_FAILED = "The deletion could not be checked.";
  static final String DRAIN_FAILED = "The organization's work could not be stopped.";
  static final String TOO_LONG = "A step took too long.";
  static final String STILL_INDEXING = "The organization's documents are still being indexed.";

  /** VERIFY found data left in these places. */
  static String remains(List<String> places) {
    return "Data of the organization is still there: " + String.join(", ", places) + ".";
  }

  /**
   * @param accountKey the pseudonym the sign-in limiter stores for an email (its sign-in attempts are found by it)
   */
  public static Behavior<Command> create(OffboardingStore store, OrgGraph graph, FileStore files,
      OffboardingHooks hooks, Function<String, String> accountKey, OffboardingSettings settings, Clock clock) {
    return create(store, graph, files, hooks, accountKey, settings, clock, Duration.ofSeconds(1));
  }

  public static Behavior<Command> create(OffboardingStore store, OrgGraph graph, FileStore files,
      OffboardingHooks hooks, Function<String, String> accountKey, OffboardingSettings settings, Clock clock,
      Duration minBackoff) {
    return Behaviors.supervise(Behaviors.<Command>setup(ctx -> Behaviors.withTimers(timers ->
            new OffboardingActor(ctx, timers, store, graph, files, hooks, accountKey, settings, clock))))
        .onFailure(SupervisorStrategy.restartWithBackoff(minBackoff, minBackoff.multipliedBy(30), 0.2));
  }

  private enum Phase { IDLE, CLAIMING, WORKING, RECORDING }

  private static final String TICK = "tick";
  private static final String TIMEOUT = "timeout";

  private final TimerScheduler<Command> timers;
  private final OffboardingStore store;
  private final OrgGraph graph;
  private final FileStore files;
  private final OffboardingHooks hooks;
  private final Function<String, String> accountKey;
  private final OffboardingSettings settings;
  private final Clock clock;
  private final Executor executor;
  private final UUID epoch = UUID.randomUUID();
  private Phase phase = Phase.IDLE;
  private OffboardingJob current;

  private OffboardingActor(ActorContext<Command> ctx, TimerScheduler<Command> timers, OffboardingStore store,
      OrgGraph graph, FileStore files, OffboardingHooks hooks, Function<String, String> accountKey,
      OffboardingSettings settings, Clock clock) {
    super(ctx);
    this.timers = timers;
    this.store = store;
    this.graph = graph;
    this.files = files;
    this.hooks = hooks;
    this.accountKey = accountKey;
    this.settings = settings;
    this.clock = clock;
    this.executor = ctx.getSystem().dispatchers()
        .lookup(DispatcherSelector.fromConfig(EnrollCheckSettings.BLOCKING_DISPATCHER));
    ctx.getSelf().tell(new Tick());
  }

  @Override
  public Receive<Command> createReceive() {
    return newReceiveBuilder()
        .onMessage(Stop.class, m -> Behaviors.stopped())
        .onMessage(Wake.class, m -> poll())
        .onMessage(Tick.class, m -> poll())
        .onMessage(Claimed.class, this::onClaimed)
        .onMessage(Worked.class, this::onWorked)
        .onMessage(TimedOut.class, this::onTimedOut)
        .onMessage(Recorded.class, this::onRecorded)
        .build();
  }

  private Behavior<Command> poll() {
    if (phase == Phase.IDLE) {
      claim();
    }
    return this;
  }

  private void claim() {
    phase = Phase.CLAIMING;
    current = null;
    timers.cancel(TICK);
    run(() -> store.claim(clock.instant(), settings.staleClaimAfter()), (job, err) -> new Claimed(epoch, job, err));
  }

  private void idle() {
    phase = Phase.IDLE;
    current = null;
    timers.startSingleTimer(TICK, new Tick(), settings.pollInterval());
  }

  private Behavior<Command> onClaimed(Claimed m) {
    if (!m.epoch().equals(epoch) || phase != Phase.CLAIMING) {
      return this;
    }
    if (m.error() != null) {
      getContext().getLog().warn("offboarding could not claim a job: {}", unwrap(m.error()).getClass().getSimpleName());
      idle();
      return this;
    }
    if (m.job().isEmpty()) {
      idle();
      return this;
    }
    current = m.job().get();
    if (current.step() == Step.DONE) {
      record(Step.DONE, Map.of());
      return this;
    }
    work(current.step());
    return this;
  }

  private void work(Step step) {
    phase = Phase.WORKING;
    UUID token = current.token();
    OrgId org = current.orgId();
    withOrg(org, () -> getContext().getLog().info("offboarding step {} started: jobId={} attempt={}", step,
        current.jobId(), current.attempts() + 1));
    timers.startSingleTimer(TIMEOUT, new TimedOut(token, step), settings.stepTimeout());
    run(() -> step(step, org), (counts, err) -> new Worked(token, step, counts, err));
  }

  private Behavior<Command> onWorked(Worked m) {
    if (!isCurrent(m.token(), Phase.WORKING) || m.step() != current.step()) {
      return this; // a late result after a timeout, or a previous incarnation's
    }
    timers.cancel(TIMEOUT);
    if (m.error() != null) {
      failed(m.step(), message(m.step(), unwrap(m.error())));
      return this;
    }
    record(m.step().next(), m.counts());
    return this;
  }

  private Behavior<Command> onTimedOut(TimedOut m) {
    if (!isCurrent(m.token(), Phase.WORKING) || m.step() != current.step()) {
      return this;
    }
    failed(m.step(), TOO_LONG);
    return this;
  }

  private boolean isCurrent(UUID token, Phase expected) {
    return phase == expected && current != null && current.token().equals(token);
  }

  /** Retried with backoff until the attempts run out, then FAILED. */
  private void failed(Step step, String error) {
    phase = Phase.RECORDING;
    OffboardingJob job = current;
    UUID token = job.token();
    boolean retry = job.attempts() + 1 < settings.maxAttempts();
    withOrg(job.orgId(), () -> getContext().getLog().warn(
        "offboarding step {} failed: jobId={} attempt={} retry={} reason={}", step, job.jobId(), job.attempts() + 1,
        retry, error));
    Supplier<Boolean> write = retry
        ? () -> store.requeue(job.jobId(), token, error, clock.instant().plus(backoff(job.attempts())), clock.instant())
        : () -> store.fail(job.jobId(), token, error, clock.instant());
    run(write, (applied, err) -> new Recorded(token, null, Boolean.TRUE.equals(applied), err));
  }

  /** The step is done: the job moves on under its token; before SETTLE it is parked for the settle delay. */
  private void record(Step next, Map<String, Long> counts) {
    phase = Phase.RECORDING;
    OffboardingJob job = current;
    UUID token = job.token();
    Supplier<Boolean> write = next == Step.SETTLE
        ? () -> store.park(job.jobId(), token, next, counts, clock.instant().plus(settings.settleDelay()),
            clock.instant())
        : () -> store.advance(job.jobId(), token, next, counts, clock.instant());
    run(write, (applied, err) -> new Recorded(token, next, Boolean.TRUE.equals(applied), err));
  }

  private Behavior<Command> onRecorded(Recorded m) {
    if (!isCurrent(m.token(), Phase.RECORDING)) {
      return this;
    }
    OffboardingJob job = current;
    if (m.error() != null) {
      // The row keeps our claim; it is claimed again once stale.
      withOrg(job.orgId(), () -> getContext().getLog().warn("offboarding could not record jobId={}: {}", job.jobId(),
          unwrap(m.error()).getClass().getSimpleName()));
      idle();
      return this;
    }
    if (!m.applied()) {
      withOrg(job.orgId(), () -> getContext().getLog().info(
          "offboarding result discarded (claim moved on): jobId={}", job.jobId()));
      claim();
      return this;
    }
    if (m.next() == null) {
      claim(); // requeued or failed
      return this;
    }
    if (m.next() == Step.SETTLE) {
      claim(); // parked until the settle delay has passed
      return this;
    }
    if (m.next() == Step.DONE) {
      withOrg(job.orgId(), () -> getContext().getLog().info("organization deleted: jobId={}", job.jobId()));
      claim();
      return this;
    }
    current = new OffboardingJob(job.jobId(), job.orgId(), job.requestedBy(), job.requestedAt(), job.state(), m.next(),
        0, job.token(), clock.instant(), null, job.lastError(), job.counts(), job.usage());
    work(m.next());
    return this;
  }

  private Duration backoff(int attempts) {
    return settings.retryDelay().multipliedBy(1L << Math.min(10, Math.max(0, attempts)));
  }

  // ---- the steps, on the blocking dispatcher -------------------------------------------------------------------

  /** A step failed for a known reason; the message is a fixed sentence. */
  static final class StepFailed extends RuntimeException {
    StepFailed(String message) {
      super(message, null, false, false);
    }
  }

  private Map<String, Long> step(Step step, OrgId org) {
    OffboardingJob job = current;
    return switch (step) {
      case DRAIN -> drain(org);
      case GRAPH -> Map.of("graph_nodes", clearGraph(org));
      case FILES -> Map.of("files", (long) files.deleteAll(org.toString()));
      case DATABASE -> {
        List<String> keys = store.accountEmails(org).stream().map(accountKey).toList();
        // The store adds the counts to the job's record in the same transaction as the deletes.
        store.deleteOrganizationData(org, job.jobId(), job.token(), keys);
        hooks.evict(org);
        yield Map.of();
      }
      case VERIFY -> verify(org, "_late");
      case SETTLE -> verify(org, "_settled");
      case DONE -> Map.of();
    };
  }

  private Map<String, Long> drain(OrgId org) {
    try {
      hooks.drain(org).toCompletableFuture().get(settings.drainTimeout().toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new StepFailed(DRAIN_FAILED);
    } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
      // Owner decision: a bounded wait, then the deletion goes on. Whatever still runs can't write: its rows' foreign
      // keys fail once the organization is gone, and VERIFY deletes late nodes and files again.
      withOrg(org, () -> LoggerFactory.getLogger(OffboardingActor.class)
          .warn("offboarding drain did not finish in {}; going on", settings.drainTimeout()));
    }
    // An indexing attempt already claimed may still write its chunks; wait (bounded) until none is live.
    long until = System.nanoTime() + settings.drainTimeout().toNanos();
    while (store.liveIndexingClaims(org, clock.instant().minus(settings.liveClaimWindow())) > 0) {
      if (System.nanoTime() > until) {
        throw new StepFailed(STILL_INDEXING);
      }
      try {
        Thread.sleep(Math.max(10, Math.min(200, settings.drainTimeout().toMillis() / 10)));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new StepFailed(DRAIN_FAILED);
      }
    }
    hooks.evict(org);
    return Map.of();
  }

  private long clearGraph(OrgId org) {
    long total = 0;
    for (long n = graph.deleteBatch(org, settings.graphBatch()); n > 0; n = graph.deleteBatch(org, settings.graphBatch())) {
      total += n;
    }
    return total;
  }

  private Map<String, Long> verify(OrgId org, String suffix) {
    Map<String, Long> counts = new LinkedHashMap<>();
    if (graph.remaining(org) > 0) {
      counts.put("graph_nodes" + suffix, clearGraph(org));
    }
    // deleteAll also removes empty folders an interrupted upload left behind.
    int late = files.deleteAll(org.toString());
    if (late > 0) {
      counts.put("files" + suffix, (long) late);
    }
    List<String> left = new ArrayList<>();
    if (graph.remaining(org) > 0) {
      left.add("knowledge graph");
    }
    if (!files.list(org.toString()).isEmpty()) {
      left.add("files");
    }
    store.leftovers(org).keySet().forEach(t -> left.add("table " + t));
    if (!left.isEmpty()) {
      throw new StepFailed(remains(left));
    }
    return counts;
  }

  private static String message(Step step, Throwable e) {
    if (e instanceof StepFailed f) {
      return f.getMessage();
    }
    return switch (step) {
      case DRAIN -> DRAIN_FAILED;
      case GRAPH -> GRAPH_FAILED;
      case FILES -> FILES_FAILED;
      case DATABASE -> DATABASE_FAILED;
      case VERIFY, SETTLE, DONE -> VERIFY_FAILED;
    };
  }

  /** DR-07: a log line about one organization names it in the MDC, like a request's lines. */
  private static void withOrg(OrgId org, Runnable log) {
    MDC.put("orgId", org.toString());
    try {
      log.run();
    } finally {
      MDC.remove("orgId");
    }
  }

  private <T> void run(Supplier<T> call, java.util.function.BiFunction<T, Throwable, Command> reply) {
    getContext().pipeToSelf(CompletableFuture.supplyAsync(call, executor), reply::apply);
  }

  private static Throwable unwrap(Throwable t) {
    return t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
  }
}
