package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.files.LocalFileStore;
import org.enrollcheck.core.offboarding.InMemoryOffboardingStore;
import org.enrollcheck.core.offboarding.OffboardingHooks;
import org.enrollcheck.core.offboarding.OffboardingJob;
import org.enrollcheck.core.offboarding.OffboardingSettings;
import org.enrollcheck.core.offboarding.OffboardingStore;
import org.enrollcheck.core.offboarding.OrgGraph;
import org.enrollcheck.core.store.InMemoryModelConnectionStore;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.InMemoryPolicyData;
import org.enrollcheck.core.store.InMemoryRequirementData;
import org.enrollcheck.core.store.InMemorySignInAttemptStore;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PacketRow;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DR-16: the deletion job runs its steps in order, resumes at its stored step after a restart, discards a result
 * whose claim moved on, retries a failing step with backoff and then ends FAILED with the organization still locked,
 * and goes on after a bounded drain.
 */
class OffboardingActorTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path data;

  static final OffboardingSettings FAST = new OffboardingSettings(Duration.ofMillis(200), Duration.ofMillis(20),
      Duration.ofSeconds(30), Duration.ofMillis(10), 3, 2, Duration.ofSeconds(10));

  final InMemoryUserStore users = new InMemoryUserStore();
  final InMemoryOrganizationStore orgs = new InMemoryOrganizationStore(Clock.systemUTC(), users);
  final InMemoryPacketData packets = new InMemoryPacketData();
  final InMemoryPolicyData policies = new InMemoryPolicyData();
  final InMemorySignInAttemptStore attempts = new InMemorySignInAttemptStore();
  final InMemoryOffboardingStore store = new InMemoryOffboardingStore(orgs, users, packets, policies,
      new InMemoryRequirementData(policies), new InMemoryApprovalStore(packets), new InMemoryModelConnectionStore(),
      attempts);
  final List<String> calls = new CopyOnWriteArrayList<>();
  /** The platform admin who asks for deletions (the store checks the requester). */
  final UUID root = users.create(new UserAccount(UUID.randomUUID(), null, "root", "root@example.org",
      Role.PLATFORM_ADMIN, "h", true, Instant.now(), null)).userId();
  LocalFileStore files;

  /** An in-memory graph with a few nodes per organization; records each call. */
  final class Graph implements OrgGraph {
    final Map<OrgId, AtomicInteger> nodes = new java.util.concurrent.ConcurrentHashMap<>();
    final AtomicBoolean down = new AtomicBoolean();
    /** When set, the first deleteBatch call blocks until it is released (a hung step). */
    volatile java.util.concurrent.CountDownLatch holdFirst;
    final AtomicInteger batches = new AtomicInteger();

    @Override
    public long deleteBatch(OrgId orgId, int limit) {
      calls.add("graph");
      if (batches.incrementAndGet() == 1 && holdFirst != null) {
        try {
          holdFirst.await(30, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      if (down.get()) {
        throw new IllegalStateException("graph down: secret detail");
      }
      AtomicInteger n = nodes.computeIfAbsent(orgId, k -> new AtomicInteger());
      int d = Math.min(limit, n.get());
      n.addAndGet(-d);
      return d;
    }

    @Override
    public long remaining(OrgId orgId) {
      return nodes.getOrDefault(orgId, new AtomicInteger()).get();
    }
  }

  final Graph graph = new Graph();

  /** Hooks that record and answer at once (or never, when told to hang). */
  final class Hooks implements OffboardingHooks {
    volatile boolean hang;

    @Override
    public CompletionStage<?> drain(OrgId orgId) {
      calls.add("drain");
      return hang ? new CompletableFuture<>() : CompletableFuture.completedFuture(null);
    }

    @Override
    public void evict(OrgId orgId) {
      calls.add("evict");
    }
  }

  final Hooks hooks = new Hooks();

  OrgId org(String name) {
    OrgId o = orgs.createWithFirstAdmin(name, Set.of("p"), null, id -> new UserAccount(UUID.randomUUID(), id, "n",
        name.toLowerCase().replace(' ', '-') + "@example.org", Role.ORG_ADMIN, "h", true, Instant.now(), null))
        .orgId();
    packets.save(new PacketRow(o, UUID.randomUUID(), "p", "DONE", Instant.now(), "{}"));
    files.put(o.toString(), "packets/p/01.md", "x".getBytes(StandardCharsets.UTF_8));
    graph.nodes.put(o, new AtomicInteger(5));
    attempts.start("key:" + name.toLowerCase().replace(' ', '-') + "@example.org", "ip", Instant.now(),
        Instant.now().minusSeconds(60));
    return o;
  }

  akka.actor.typed.ActorRef<OffboardingActor.Command> spawn(OffboardingStore s, OffboardingSettings settings) {
    return testKit.spawn(OffboardingActor.create(s, graph, files, hooks, email -> "key:" + email, settings,
        Clock.systemUTC(), Duration.ofMillis(50)));
  }

  OffboardingJob await(UUID jobId, OffboardingJob.State state) {
    DurableFixture.eventually(() -> store.job(jobId).orElseThrow().state() == state);
    return store.job(jobId).orElseThrow();
  }

  @Test
  void runsEveryStepInOrderAndLeavesTheOtherOrganization() {
    files = new LocalFileStore(data);
    OrgId a = org("Org A");
    OrgId b = org("Org B");
    var job = store.request(a, root, Instant.now());
    var actor = spawn(store, FAST);

    OffboardingJob done = await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(done.step()).isEqualTo(OffboardingJob.Step.DONE);
    // DRAIN (drain, evict), GRAPH (3 batches of 2 and the empty one), FILES, DATABASE (evict), VERIFY.
    assertThat(calls).containsExactly("drain", "evict", "graph", "graph", "graph", "graph", "evict");
    assertThat(done.counts()).containsEntry("graph_nodes", 5L).containsEntry("files", 1L)
        .containsEntry("organizations", 1L).containsEntry("sign_in_attempts", 1L).containsEntry("packets", 1L);
    assertThat(store.leftovers(a)).isEmpty();
    assertThat(files.list(a.toString())).isEmpty();
    assertThat(graph.remaining(a)).isZero();

    assertThat(orgs.active(b)).isTrue();
    assertThat(store.leftovers(b)).containsKeys("organizations", "users", "packets");
    assertThat(files.list(b.toString())).containsExactly("packets/p/01.md");
    assertThat(graph.remaining(b)).isEqualTo(5);
    assertThat(attempts.all()).hasSize(1);
    testKit.stop(actor);
  }

  @Test
  void resumesAtItsStoredStepAfterARestart() {
    files = new LocalFileStore(data);
    OrgId a = org("Org C");
    var job = store.request(a, root, Instant.now());
    // A previous incarnation finished DRAIN and GRAPH, then died holding the job in FILES.
    var held = store.claim(Instant.now(), Duration.ofMinutes(1)).orElseThrow();
    store.advance(job.jobId(), held.token(), OffboardingJob.Step.FILES, Map.of("graph_nodes", 5L), Instant.now());
    graph.nodes.get(a).set(0);
    var settings = new OffboardingSettings(Duration.ofMillis(100), Duration.ofMillis(20), Duration.ofMillis(300),
        Duration.ofMillis(10), 3, 2, Duration.ofMillis(200));
    var actor = spawn(store, settings);

    OffboardingJob done = await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(calls).as("no drain and no graph deletes again; only VERIFY's check and DATABASE's evict")
        .containsExactly("evict");
    assertThat(done.counts()).containsEntry("graph_nodes", 5L).containsEntry("files", 1L);
    assertThat(store.leftovers(a)).isEmpty();
    testKit.stop(actor);
  }

  @Test
  void aResultWhoseClaimMovedOnIsDiscarded() {
    files = new LocalFileStore(data);
    OrgId a = org("Org D");
    var job = store.request(a, root, Instant.now());
    AtomicBoolean stolen = new AtomicBoolean();
    // Another claimant takes the job over while this actor works on DRAIN; its advance must change nothing.
    OffboardingStore thief = new Delegating(store) {
      @Override
      public boolean advance(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts,
          Instant now) {
        if (stolen.compareAndSet(false, true)) {
          store.claim(Instant.now().plus(Duration.ofDays(1)), Duration.ofMinutes(1)).orElseThrow();
        }
        return super.advance(jobId, token, next, counts, now);
      }

      @Override
      public Optional<OffboardingJob> claim(Instant now, Duration staleAfter) {
        return stolen.get() ? Optional.empty() : super.claim(now, staleAfter);
      }
    };
    var actor = spawn(thief, FAST);
    DurableFixture.eventually(stolen::get);
    // Give the actor time to (wrongly) go on.
    sleep(300);
    OffboardingJob j = store.job(job.jobId()).orElseThrow();
    assertThat(j.step()).as("the stale DRAIN result did not move the job").isEqualTo(OffboardingJob.Step.DRAIN);
    assertThat(j.state()).isEqualTo(OffboardingJob.State.RUNNING);
    assertThat(calls).doesNotContain("graph");
    assertThat(store.leftovers(a)).containsKey("organizations");
    testKit.stop(actor);
  }

  @Test
  void aFailingStepIsRetriedThenTheJobFailsVisiblyAndCanBeRetried() {
    files = new LocalFileStore(data);
    OrgId a = org("Org E");
    graph.down.set(true);
    var job = store.request(a, root, Instant.now());
    var actor = spawn(store, FAST);

    OffboardingJob failed = await(job.jobId(), OffboardingJob.State.FAILED);
    assertThat(failed.step()).isEqualTo(OffboardingJob.Step.GRAPH);
    assertThat(failed.attempts()).isEqualTo(3);
    assertThat(failed.lastError()).isEqualTo(OffboardingActor.GRAPH_FAILED).doesNotContain("secret");
    assertThat(calls.stream().filter("graph"::equals).count()).isEqualTo(3);
    assertThat(orgs.deleting(a)).as("still locked").isTrue();
    assertThat(orgs.active(a)).isFalse();
    assertThat(store.leftovers(a)).containsKeys("organizations", "users", "packets");
    sleep(200);
    assertThat(store.job(job.jobId()).orElseThrow().state()).as("stays FAILED").isEqualTo(OffboardingJob.State.FAILED);

    graph.down.set(false);
    assertThat(store.retry(job.jobId(), Instant.now())).isTrue();
    actor.tell(new OffboardingActor.Wake());
    await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(store.leftovers(a)).isEmpty();
    testKit.stop(actor);
  }

  @Test
  void aDrainThatNeverEndsIsWaitedForOnlyUpToItsTimeout() {
    files = new LocalFileStore(data);
    OrgId a = org("Org F");
    hooks.hang = true;
    var job = store.request(a, root, Instant.now());
    var actor = spawn(store, FAST);
    await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(calls).startsWith("drain", "evict");
    testKit.stop(actor);
  }

  @Test
  void verifyDeletesLateNodesAndFilesAndFailsOnRowsLeft() {
    files = new LocalFileStore(data);
    OrgId a = org("Org G");
    var job = store.request(a, root, Instant.now());
    // A row written behind the deletion (a late save) would be found by VERIFY.
    OffboardingStore lateRow = new Delegating(store) {
      @Override
      public Map<String, Long> deleteOrganizationData(OrgId orgId, UUID jobId, UUID token, List<String> keys) {
        var counts = super.deleteOrganizationData(orgId, jobId, token, keys);
        files.put(orgId.toString(), "late/.put-1.tmp", new byte[] {1});
        graph.nodes.get(orgId).set(1);
        packets.save(new PacketRow(orgId, UUID.randomUUID(), "p", "DONE", Instant.now(), "{}"));
        return counts;
      }
    };
    var actor = spawn(lateRow, FAST);
    OffboardingJob failed = await(job.jobId(), OffboardingJob.State.FAILED);
    assertThat(failed.step()).isEqualTo(OffboardingJob.Step.VERIFY);
    assertThat(failed.lastError()).isEqualTo("Data of the organization is still there: table packets.");
    assertThat(graph.remaining(a)).as("late node deleted again").isZero();
    assertThat(files.list(a.toString())).as("late file deleted again").isEmpty();
    testKit.stop(actor);
  }

  /**
   * Finding 1(d): a node and a file that land after VERIFY has checked are removed by SETTLE, after the settle delay,
   * and only then is the job DONE.
   */
  @Test
  void writesThatLandAfterVerifyAreSweptBySettleBeforeDone() {
    files = new LocalFileStore(data);
    OrgId a = org("Org H");
    var job = store.request(a, root, Instant.now());
    AtomicBoolean landed = new AtomicBoolean();
    OffboardingStore late = new Delegating(store) {
      @Override
      public Map<String, Long> leftovers(OrgId orgId) {
        // VERIFY's last check: its graph and file checks are already done when these writes land.
        if (landed.compareAndSet(false, true)) {
          graph.nodes.get(orgId).set(3);
          files.put(orgId.toString(), "packets/late/01.md", new byte[] {1});
          files.put(orgId.toString(), "packets/late/.put-9.tmp", new byte[] {2});
        }
        return super.leftovers(orgId);
      }
    };
    var settle = new OffboardingSettings(Duration.ofMillis(100), Duration.ofMillis(20), Duration.ofSeconds(30),
        Duration.ofMillis(10), 3, 2, Duration.ofSeconds(10), Duration.ofSeconds(10), Duration.ofMillis(400));
    var actor = spawn(late, settle);
    DurableFixture.eventually(landed::get);
    DurableFixture.eventually(() -> store.job(job.jobId()).orElseThrow().step() == OffboardingJob.Step.SETTLE);
    OffboardingJob parked = store.job(job.jobId()).orElseThrow();
    assertThat(parked.state()).as("parked until the settle delay").isEqualTo(OffboardingJob.State.QUEUED);
    assertThat(graph.remaining(a)).as("not swept yet").isEqualTo(3);

    OffboardingJob done = await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(done.counts()).containsEntry("graph_nodes_settled", 3L).containsEntry("files_settled", 2L);
    assertThat(graph.remaining(a)).isZero();
    assertThat(files.list(a.toString())).isEmpty();
    assertThat(data.resolve(a.toString())).doesNotExist();
    assertThat(store.leftovers(a)).isEmpty();
    testKit.stop(actor);
  }

  /** Finding 1(b): DRAIN waits for a live indexing claim, then fails and retries; it never goes on past it. */
  @Test
  void drainWaitsForALiveIndexingClaimThenFailsAndRetries() {
    files = new LocalFileStore(data);
    OrgId a = org("Org I");
    var doc = org.enrollcheck.core.store.PolicyDocument.queued(UUID.randomUUID(), a, "p", "x.md", "k", 1,
        Instant.now(), "n");
    policies.add(doc);
    var claim = policies.claim(Instant.now(), Duration.ofMinutes(5)).orElseThrow();
    var job = store.request(a, root, Instant.now());
    var settings = new OffboardingSettings(Duration.ofMillis(100), Duration.ofMillis(20), Duration.ofSeconds(30),
        Duration.ofMillis(10), 2, 2, Duration.ofSeconds(10), Duration.ofMinutes(5), Duration.ZERO);
    var actor = spawn(store, settings);
    OffboardingJob failed = await(job.jobId(), OffboardingJob.State.FAILED);
    assertThat(failed.step()).isEqualTo(OffboardingJob.Step.DRAIN);
    assertThat(failed.lastError()).isEqualTo(OffboardingActor.STILL_INDEXING);
    assertThat(calls).doesNotContain("graph");

    // The indexer finishes (here: fails) its attempt; the retried job goes on to the end.
    policies.recordFailed(doc.id(), claim.token(), "x", Instant.now());
    store.retry(job.jobId(), Instant.now());
    actor.tell(new OffboardingActor.Wake());
    await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(store.leftovers(a)).isEmpty();
    testKit.stop(actor);
  }

  /**
   * Finding 4: a step that hangs past its timeout is retried under a new claim; when the hung call finally returns,
   * its result changes nothing.
   */
  @Test
  void aHungStepsLateResultChangesNothing() {
    files = new LocalFileStore(data);
    OrgId a = org("Org J");
    var release = new java.util.concurrent.CountDownLatch(1);
    graph.holdFirst = release;
    var job = store.request(a, root, Instant.now());
    var settings = new OffboardingSettings(Duration.ofMillis(100), Duration.ofMillis(20), Duration.ofSeconds(5),
        Duration.ofMillis(10), 3, 2, Duration.ofMillis(300));
    var actor = spawn(store, settings);
    OffboardingJob done = await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(calls.stream().filter("graph"::equals).count()).as("the hung call and the retry's calls")
        .isGreaterThan(1);
    release.countDown();
    sleep(300);
    OffboardingJob after = store.job(job.jobId()).orElseThrow();
    assertThat(after).isEqualTo(done);
    assertThat(after.counts()).containsEntry("graph_nodes", 5L);
    assertThat(store.leftovers(a)).isEmpty();
    testKit.stop(actor);
  }

  /** Finding 4: an actor that stops while holding a job; the next one takes the stale claim over and finishes. */
  @Test
  void anActorRestartedWhileHoldingAJobResumesIt() {
    files = new LocalFileStore(data);
    OrgId a = org("Org K");
    var release = new java.util.concurrent.CountDownLatch(1);
    graph.holdFirst = release;
    var job = store.request(a, root, Instant.now());
    var settings = new OffboardingSettings(Duration.ofMillis(100), Duration.ofMillis(20), Duration.ofMillis(1500),
        Duration.ofMillis(10), 3, 2, Duration.ofSeconds(1));
    var first = spawn(store, settings);
    DurableFixture.eventually(() -> graph.batches.get() == 1);
    UUID held = store.job(job.jobId()).orElseThrow().token();
    testKit.stop(first);

    var second = spawn(store, settings);
    OffboardingJob done = await(job.jobId(), OffboardingJob.State.DONE);
    assertThat(calls.stream().filter("drain"::equals).count()).as("DRAIN is not run again").isEqualTo(1);
    assertThat(done.counts()).containsEntry("graph_nodes", 5L);
    assertThat(store.leftovers(a)).isEmpty();
    assertThat(held).isNotNull();
    release.countDown();
    sleep(200);
    assertThat(store.job(job.jobId()).orElseThrow()).isEqualTo(done);
    testKit.stop(second);
  }

  /** Finding 4: the settings refuse a drain that could outlast its step, and a stale claim shorter than a step. */
  @Test
  void settingsRefuseInconsistentTimeouts() {
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> new OffboardingSettings(Duration.ofSeconds(10),
        Duration.ofSeconds(1), Duration.ofMinutes(5), Duration.ofSeconds(1), 3, 10, Duration.ofSeconds(10)))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("drainTimeout");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> new OffboardingSettings(Duration.ofSeconds(1),
        Duration.ofSeconds(1), Duration.ofSeconds(10), Duration.ofSeconds(1), 3, 10, Duration.ofSeconds(10)))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("staleClaimAfter");
    assertThat(OffboardingSettings.DEFAULTS.drainTimeout()).isLessThan(OffboardingSettings.DEFAULTS.stepTimeout());
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** Forwards every call to the store; tests override one. */
  static class Delegating implements OffboardingStore {
    final OffboardingStore d;

    Delegating(OffboardingStore d) {
      this.d = d;
    }

    @Override
    public OffboardingJob request(OrgId orgId, UUID requestedBy, Instant now) {
      return d.request(orgId, requestedBy, now);
    }

    @Override
    public Optional<OffboardingJob> job(UUID jobId) {
      return d.job(jobId);
    }

    @Override
    public List<OffboardingJob> jobs() {
      return d.jobs();
    }

    @Override
    public boolean retry(UUID jobId, Instant now) {
      return d.retry(jobId, now);
    }

    @Override
    public Optional<OffboardingJob> claim(Instant now, Duration staleAfter) {
      return d.claim(now, staleAfter);
    }

    @Override
    public boolean advance(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts, Instant now) {
      return d.advance(jobId, token, next, counts, now);
    }

    @Override
    public boolean requeue(UUID jobId, UUID token, String error, Instant notBefore, Instant now) {
      return d.requeue(jobId, token, error, notBefore, now);
    }

    @Override
    public boolean fail(UUID jobId, UUID token, String error, Instant now) {
      return d.fail(jobId, token, error, now);
    }

    @Override
    public List<String> accountEmails(OrgId orgId) {
      return d.accountEmails(orgId);
    }

    @Override
    public Map<String, Long> deleteOrganizationData(OrgId orgId, UUID jobId, UUID token, List<String> accountKeys) {
      return d.deleteOrganizationData(orgId, jobId, token, accountKeys);
    }

    @Override
    public boolean park(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts, Instant notBefore,
        Instant now) {
      return d.park(jobId, token, next, counts, notBefore, now);
    }

    @Override
    public long liveIndexingClaims(OrgId orgId, Instant since) {
      return d.liveIndexingClaims(orgId, since);
    }

    @Override
    public Map<String, Long> leftovers(OrgId orgId) {
      return d.leftovers(orgId);
    }
  }
}
