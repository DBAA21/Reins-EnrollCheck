package org.enrollcheck.core.actors;

import akka.actor.typed.Behavior;
import akka.actor.typed.DispatcherSelector;
import akka.actor.typed.SupervisorStrategy;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.actor.typed.javadsl.TimerScheduler;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.model.Page;
import org.enrollcheck.core.config.KnowledgeSettings;
import org.enrollcheck.core.files.FileStore;
import org.enrollcheck.core.knowledge.Chunker;
import org.enrollcheck.core.knowledge.PolicyChunker;
import org.enrollcheck.core.knowledge.PolicyIndex;
import org.enrollcheck.core.packet.DocumentTextExtractor;
import org.enrollcheck.core.packet.TextExtractors;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyJobs;
import org.enrollcheck.core.store.StoreUnavailableException;

/**
 * Indexes and removes organization policy documents in the background (DR-12, KL-01, KL-02), one job at a time,
 * outside any HTTP request. Domain-free: it splits whatever text a document has.
 *
 * <p>Phases: idle → claiming → working(job) → recording → claiming ... An upload or removal sends {@link Wake}; a
 * timer polls every {@code poll-interval} otherwise. Every blocking call (the job table, the file, the search index)
 * runs on the indexer's own small dispatcher and comes back through pipeToSelf (NFR-05), so a slow document never
 * takes a thread reviews need.
 *
 * <p>Fencing (review finding 1): every result message carries the job's claim token, and one that isn't the current
 * job's is ignored: a late result after a timeout, or a result of the previous incarnation after a restart. The job
 * table applies a record only under the current token and status, so REMOVING always wins. An attempt that takes
 * longer than {@code index-timeout} ends FAILED without retry (owner decision); its thread may still finish, and its
 * result is then ignored. Transient failures (store or index unavailable) are retried after {@code retry-delay},
 * doubled each time, up to {@code max-attempts} claims; anything else ends FAILED. Errors are fixed plain sentences,
 * never document text or exception text. An unexpected error restarts the actor with backoff; an INDEXING claim it
 * held is claimed again once older than {@code stale-claim-after}.
 */
public final class PolicyIndexer extends AbstractBehavior<PolicyIndexer.Command> {

  public sealed interface Command {}

  /** Look for work now (an upload or removal happened). */
  public record Wake() implements Command {}

  /**
   * Stops the indexer (server shutdown). A job it was working on stays claimed and is claimed again once stale, so
   * nothing is lost.
   */
  public record Stop() implements Command {}

  private record Tick() implements Command {}

  private record Claimed(UUID epoch, Optional<PolicyJobs.Job> job, Throwable error) implements Command {}

  private record Worked(UUID token, Outcome outcome) implements Command {}

  private record TimedOut(UUID token) implements Command {}

  private record Recorded(UUID token, boolean applied, Throwable error) implements Command {}

  /** What one job's work came to. */
  sealed interface Outcome {}

  record Indexed(List<Passage> passages) implements Outcome {}

  record Removed() implements Outcome {}

  /** {@code retry}: a transient failure worth another attempt. */
  record Failed(String error, boolean retry) implements Outcome {}

  // Fixed plain sentences for the document's status row (they reach the browser; no document or exception text).
  static final String MISSING_FILE = "The uploaded file could not be found.";
  static final String UNSUPPORTED = "This file type can't be indexed. Upload a PDF, text or Markdown file.";
  static final String UNREADABLE = "The file could not be read.";
  static final String NO_TEXT = "No text could be read from this file. A scanned PDF needs a text layer.";
  static final String UNAVAILABLE = "The search index was not available.";
  static final String TOO_LONG = "Indexing took too long.";
  static final String DELETING = "The organization is being deleted.";

  public static Behavior<Command> create(PolicyJobs jobs, PolicyIndex index, FileStore files,
      KnowledgeSettings settings, Clock clock) {
    return create(jobs, index, files, settings, clock, Duration.ofSeconds(1));
  }

  /** {@code minBackoff}: the first restart delay after an unexpected error (up to 30 times that). */
  public static Behavior<Command> create(PolicyJobs jobs, PolicyIndex index, FileStore files,
      KnowledgeSettings settings, Clock clock, Duration minBackoff) {
    return create(jobs, index, files, settings, clock, minBackoff, org -> true);
  }

  /**
   * {@code active}: whether an organization may still get chunks (DR-16); asked right before every index write, so a
   * document of an organization that is being deleted is never written to the search index.
   */
  public static Behavior<Command> create(PolicyJobs jobs, PolicyIndex index, FileStore files,
      KnowledgeSettings settings, Clock clock, Duration minBackoff,
      java.util.function.Predicate<org.enrollcheck.core.store.OrgId> active) {
    return Behaviors.supervise(Behaviors.<Command>setup(ctx -> Behaviors.withTimers(timers ->
            new PolicyIndexer(ctx, timers, jobs, index, files, settings, clock, active))))
        .onFailure(SupervisorStrategy.restartWithBackoff(minBackoff, minBackoff.multipliedBy(30), 0.2));
  }

  private enum Phase { IDLE, CLAIMING, WORKING, RECORDING }

  private static final String TICK = "tick";
  private static final String TIMEOUT = "timeout";

  private final TimerScheduler<Command> timers;
  private final PolicyJobs jobs;
  private final PolicyIndex index;
  private final FileStore files;
  private final KnowledgeSettings settings;
  private final Clock clock;
  private final PolicyChunker chunker;
  private final java.util.function.Predicate<org.enrollcheck.core.store.OrgId> active;
  private final Executor executor;
  /** This incarnation: a claim answered to a previous one is not ours. */
  private final UUID epoch = UUID.randomUUID();
  private Phase phase = Phase.IDLE;
  private PolicyJobs.Job current;

  private PolicyIndexer(ActorContext<Command> ctx, TimerScheduler<Command> timers, PolicyJobs jobs, PolicyIndex index,
      FileStore files, KnowledgeSettings settings, Clock clock,
      java.util.function.Predicate<org.enrollcheck.core.store.OrgId> active) {
    super(ctx);
    this.active = active;
    this.timers = timers;
    this.jobs = jobs;
    this.index = index;
    this.files = files;
    this.settings = settings;
    this.clock = clock;
    this.chunker = new PolicyChunker(new Chunker(), Chunker.DEFAULT_MAX_WORDS, settings.maxPassagesPerDocument());
    this.executor = ctx.getSystem().dispatchers()
        .lookup(DispatcherSelector.fromConfig(KnowledgeSettings.INDEXING_DISPATCHER));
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

  /** Claims the next job when idle; otherwise the current job ends with a claim of the next one anyway. */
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
    run(() -> jobs.claim(clock.instant(), settings.staleClaimAfter()),
        (job, err) -> new Claimed(epoch, job, err));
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
      getContext().getLog().warn("policy indexer could not claim a job: {}", m.error().getClass().getSimpleName());
      idle();
      return this;
    }
    if (m.job().isEmpty()) {
      idle();
      return this;
    }
    PolicyJobs.Job job = m.job().get();
    current = job;
    PolicyDocument d = job.document();
    if (job.kind() == PolicyJobs.Kind.INDEX && d.attempts() > settings.maxAttempts()) {
      // A claim found stale more often than allowed: its indexer kept dying on it.
      record(new Failed(TOO_LONG, false));
      return this;
    }
    phase = Phase.WORKING;
    UUID token = job.token();
    timers.startSingleTimer(TIMEOUT, new TimedOut(token), settings.indexTimeout());
    run(() -> job.kind() == PolicyJobs.Kind.INDEX ? indexDocument(d) : removeDocument(d),
        (outcome, err) -> new Worked(token, err != null ? new Failed(UNREADABLE, false) : outcome));
    return this;
  }

  private Behavior<Command> onWorked(Worked m) {
    if (!isCurrent(m.token(), Phase.WORKING)) {
      return this; // a late result after a timeout, or a previous incarnation's
    }
    timers.cancel(TIMEOUT);
    record(m.outcome());
    return this;
  }

  private Behavior<Command> onTimedOut(TimedOut m) {
    if (!isCurrent(m.token(), Phase.WORKING)) {
      return this;
    }
    // Owner decision: a timed-out attempt can't be cancelled; it ends FAILED with no retry. Removal tries again.
    record(current.kind() == PolicyJobs.Kind.INDEX ? new Failed(TOO_LONG, false) : new Failed(TOO_LONG, true));
    return this;
  }

  private boolean isCurrent(UUID token, Phase expected) {
    return phase == expected && current != null && current.token().equals(token);
  }

  /** Writes the outcome under the job's token; the table discards it if the token or status moved on. */
  private void record(Outcome outcome) {
    phase = Phase.RECORDING;
    PolicyJobs.Job job = current;
    PolicyDocument d = job.document();
    UUID id = d.id();
    UUID token = job.token();
    Supplier<Boolean> write = switch (outcome) {
      case Indexed i -> () -> jobs.recordReady(id, token, i.passages(), clock.instant());
      case Removed r -> () -> jobs.recordRemoved(id, token, clock.instant());
      case Failed f when f.retry() && (job.kind() == PolicyJobs.Kind.REMOVE || d.attempts() < settings.maxAttempts())
          -> () -> jobs.requeue(id, token, f.error(), clock.instant().plus(backoff(d.attempts())));
      case Failed f -> () -> jobs.recordFailed(id, token, f.error(), clock.instant());
    };
    if (outcome instanceof Failed f) {
      withOrg(d, () -> getContext().getLog().warn(
          "policy document {} failed: orgId={} documentId={} attempt={} retry={} reason={}",
          job.kind() == PolicyJobs.Kind.INDEX ? "indexing" : "removal", d.orgId(), id, d.attempts(), f.retry(),
          f.error()));
    }
    run(write, (applied, err) -> new Recorded(token, Boolean.TRUE.equals(applied), err));
  }

  /** DR-07: a log line about one document names its organization in the MDC, like a request's lines. */
  private static void withOrg(PolicyDocument d, Runnable log) {
    org.slf4j.MDC.put("orgId", d.orgId().toString());
    try {
      log.run();
    } finally {
      org.slf4j.MDC.remove("orgId");
    }
  }

  private Duration backoff(int attempts) {
    return settings.retryDelay().multipliedBy(1L << Math.min(10, Math.max(0, attempts - 1)));
  }

  private Behavior<Command> onRecorded(Recorded m) {
    if (!isCurrent(m.token(), Phase.RECORDING)) {
      return this;
    }
    if (m.error() != null) {
      Throwable cause = unwrap(m.error());
      if (cause instanceof StoreUnavailableException) {
        // The row keeps our claim; it is claimed again once stale.
        PolicyDocument d = current.document();
        withOrg(d, () -> getContext().getLog().warn("policy indexer could not record documentId={}: store unavailable",
            d.id()));
        idle();
        return this;
      }
      throw new IllegalStateException("recording a policy indexing result failed", cause);
    }
    if (!m.applied()) {
      PolicyDocument d = current.document();
      withOrg(d, () -> getContext().getLog().info("policy indexing result discarded (claim moved on): documentId={}",
          d.id()));
    }
    claim();
    return this;
  }

  // ---- the work, on the indexing dispatcher ------------------------------------------------------------------

  private Outcome indexDocument(PolicyDocument d) {
    byte[] content;
    try {
      content = files.get(d.orgId().toString(), d.fileKey()).orElse(null);
    } catch (RuntimeException e) {
      return new Failed(UNAVAILABLE, true);
    }
    if (content == null) {
      return new Failed(MISSING_FILE, false);
    }
    DocumentTextExtractor extractor = TextExtractors.forName(d.fileName()).orElse(null);
    if (extractor == null) {
      return new Failed(UNSUPPORTED, false);
    }
    String text;
    try {
      text = extractor.extract(content).stream().map(Page::text).collect(Collectors.joining("\n\n"));
    } catch (IOException | RuntimeException e) {
      return new Failed(UNREADABLE, false);
    }
    PolicyChunker.Result result;
    try {
      result = chunker.chunk(d.id().toString(), d.fileName(), text);
    } catch (PolicyChunker.TooManyPassages e) {
      return new Failed(e.getMessage(), false);
    }
    if (result.passages().isEmpty()) {
      return new Failed(NO_TEXT, false);
    }
    try {
      if (!active.test(d.orgId())) {
        return new Failed(DELETING, false); // DR-16: checked right before the write
      }
      index.index(d.orgId(), d.pluginId(), d.id().toString(), result);
    } catch (RuntimeException e) {
      return new Failed(UNAVAILABLE, true);
    }
    return new Indexed(result.passages());
  }

  private Outcome removeDocument(PolicyDocument d) {
    try {
      index.remove(d.orgId(), d.id().toString());
      files.delete(d.orgId().toString(), d.fileKey());
      return new Removed();
    } catch (RuntimeException e) {
      return new Failed(UNAVAILABLE, true);
    }
  }

  private <T> void run(Supplier<T> call, java.util.function.BiFunction<T, Throwable, Command> reply) {
    getContext().pipeToSelf(CompletableFuture.supplyAsync(call, executor), reply::apply);
  }

  private static Throwable unwrap(Throwable t) {
    return t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
  }
}
