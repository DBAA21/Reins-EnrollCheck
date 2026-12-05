package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.config.KnowledgeSettings;
import org.enrollcheck.core.files.LocalFileStore;
import org.enrollcheck.core.knowledge.InMemoryPolicyIndex;
import org.enrollcheck.core.knowledge.PolicyChunker;
import org.enrollcheck.core.store.InMemoryPolicyData;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyDocument.Status;
import org.enrollcheck.core.store.PolicyJobs;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DR-12, KL-01, KL-02 and review finding 1: the indexer indexes and removes documents in the background, fences every
 * result with its claim token, gives up on a slow attempt without retry, retries transient failures, and survives a
 * restart without recording a previous incarnation's result.
 */
class PolicyIndexerTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path dir;

  static final String TEXT = "# Visitors\nEvery visitor signs in.\n\n## Badges\nBadges are worn at all times.";

  /** A clock the test moves forward. */
  static final class TestClock extends Clock {
    private volatile Instant now = Instant.parse("2026-12-05T10:00:00Z");

    void advance(Duration d) {
      now = now.plus(d);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }
  }

  /** The in-memory index, with an optional gate that holds the first indexing call, and scripted failures. */
  static final class GatedIndex implements org.enrollcheck.core.knowledge.PolicyIndex {
    final InMemoryPolicyIndex inner = new InMemoryPolicyIndex();
    final CountDownLatch gate;
    final CountDownLatch entered = new CountDownLatch(1);
    final AtomicInteger calls = new AtomicInteger();
    volatile int failures;

    GatedIndex(CountDownLatch gate, int failures) {
      this.gate = gate;
      this.failures = failures;
    }

    @Override
    public void index(OrgId orgId, String pluginId, String documentId, PolicyChunker.Result result) {
      int call = calls.incrementAndGet();
      entered.countDown();
      if (gate != null && call == 1) {
        try {
          gate.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      if (failures-- > 0) {
        throw new IllegalStateException("index down");
      }
      inner.index(orgId, pluginId, documentId, result);
    }

    @Override
    public void remove(OrgId orgId, String documentId) {
      inner.remove(orgId, documentId);
    }

    @Override
    public int chunkCount(OrgId orgId, String documentId) {
      return inner.chunkCount(orgId, documentId);
    }
  }

  /** The in-memory queue; {@code failRecordFailed} makes the first recordFailed throw an unexpected error. */
  static final class Jobs implements org.enrollcheck.core.store.PolicyStore, PolicyJobs {
    final InMemoryPolicyData inner = new InMemoryPolicyData();
    volatile boolean failRecordFailed;
    final AtomicInteger readyRecords = new AtomicInteger();

    @Override
    public boolean recordFailed(UUID documentId, UUID token, String error, Instant now) {
      if (failRecordFailed) {
        failRecordFailed = false;
        throw new IllegalStateException("bug");
      }
      return inner.recordFailed(documentId, token, error, now);
    }

    @Override
    public boolean recordReady(UUID documentId, UUID token, List<Passage> passages, Instant now) {
      readyRecords.incrementAndGet();
      return inner.recordReady(documentId, token, passages, now);
    }

    @Override
    public java.util.Optional<Job> claim(Instant now, Duration staleAfter) {
      return inner.claim(now, staleAfter);
    }

    @Override
    public boolean requeue(UUID documentId, UUID token, String error, Instant notBefore) {
      return inner.requeue(documentId, token, error, notBefore);
    }

    @Override
    public boolean recordRemoved(UUID documentId, UUID token, Instant now) {
      return inner.recordRemoved(documentId, token, now);
    }

    @Override
    public void add(PolicyDocument document) {
      inner.add(document);
    }

    @Override
    public List<PolicyDocument> list(OrgId orgId) {
      return inner.list(orgId);
    }

    @Override
    public java.util.Optional<PolicyDocument> find(OrgId orgId, UUID documentId) {
      return inner.find(orgId, documentId);
    }

    @Override
    public boolean requestRemoval(OrgId orgId, UUID documentId) {
      return inner.requestRemoval(orgId, documentId);
    }

    @Override
    public List<org.enrollcheck.core.store.PolicyPassage> readyPassages(OrgId orgId, String pluginId) {
      return inner.readyPassages(orgId, pluginId);
    }
  }

  final OrgId org = OrgId.random();
  final TestClock clock = new TestClock();
  final Jobs jobs = new Jobs();

  LocalFileStore files() {
    return new LocalFileStore(dir);
  }

  static KnowledgeSettings settings(Duration indexTimeout, int maxPassages) {
    return new KnowledgeSettings(Duration.ofMillis(100), indexTimeout, indexTimeout.plusSeconds(60), 2,
        Duration.ofSeconds(30), maxPassages, 4);
  }

  PolicyDocument upload(String fileName, byte[] content) {
    UUID id = UUID.randomUUID();
    String key = "knowledge/" + id + "/" + fileName;
    files().put(org.toString(), key, content);
    var d = PolicyDocument.queued(id, org, "p", fileName, key, content.length, clock.instant(), "dana");
    jobs.add(d);
    return d;
  }

  ActorRef<PolicyIndexer.Command> indexer(org.enrollcheck.core.knowledge.PolicyIndex index, KnowledgeSettings s) {
    return testKit.spawn(PolicyIndexer.create(jobs, index, files(), s, clock, Duration.ofMillis(10)));
  }

  PolicyDocument awaitStatus(PolicyDocument d, Status status) {
    TestProbe<Object> probe = testKit.createTestProbe();
    return probe.awaitAssert(Duration.ofSeconds(5), () -> {
      var now = jobs.find(org, d.id()).orElseThrow();
      assertThat(now.status()).isEqualTo(status);
      return now;
    });
  }

  @Test
  void aTextDocumentBecomesReadyWithItsPassagesIndexed() {
    var index = new InMemoryPolicyIndex();
    var d = upload("rules.md", TEXT.getBytes(StandardCharsets.UTF_8));
    indexer(index, settings(Duration.ofSeconds(5), 500));

    var ready = awaitStatus(d, Status.READY);
    assertThat(ready.passageCount()).isEqualTo(2);
    assertThat(ready.attempts()).isEqualTo(1);
    assertThat(jobs.readyPassages(org, "p")).extracting(p -> p.passage().chunkId())
        .containsExactly("policy:" + d.id() + "#1", "policy:" + d.id() + "#2");
    assertThat(index.chunkCount(org, d.id().toString())).isEqualTo(2);
  }

  @Test
  void aPdfWithoutTextFailsWithAPlainSentence() throws Exception {
    var out = new ByteArrayOutputStream();
    try (PDDocument pdf = new PDDocument()) {
      pdf.addPage(new PDPage());
      pdf.save(out);
    }
    var index = new InMemoryPolicyIndex();
    var d = upload("scan.pdf", out.toByteArray());
    indexer(index, settings(Duration.ofSeconds(5), 500));

    var failed = awaitStatus(d, Status.FAILED);
    assertThat(failed.error()).isEqualTo(PolicyIndexer.NO_TEXT);
    assertThat(failed.attempts()).as("not retried").isEqualTo(1);
    assertThat(index.chunkCount(org, d.id().toString())).isZero();
  }

  @Test
  void aDocumentWithTooManyPassagesIsRefusedAsAWhole() {
    var index = new InMemoryPolicyIndex();
    var d = upload("long.txt", "## A\none\n## B\ntwo\n## C\nthree".getBytes(StandardCharsets.UTF_8));
    indexer(index, settings(Duration.ofSeconds(5), 2));

    assertThat(awaitStatus(d, Status.FAILED).error()).isEqualTo("The document has more than 2 passages.");
    assertThat(index.chunkCount(org, d.id().toString())).isZero();
    assertThat(jobs.readyPassages(org, "p")).isEmpty();
  }

  @Test
  void anUnsupportedFileTypeFails() {
    var d = upload("rules.docx", new byte[] {1, 2, 3});
    indexer(new InMemoryPolicyIndex(), settings(Duration.ofSeconds(5), 500));
    assertThat(awaitStatus(d, Status.FAILED).error()).isEqualTo(PolicyIndexer.UNSUPPORTED);
  }

  @Test
  void aTransientFailureIsRetriedAfterItsDelayThenFails() {
    var index = new GatedIndex(null, 10);
    var d = upload("rules.md", TEXT.getBytes(StandardCharsets.UTF_8));
    var indexer = indexer(index, settings(Duration.ofSeconds(5), 500));

    TestProbe<Object> probe = testKit.createTestProbe();
    var queued = probe.awaitAssert(Duration.ofSeconds(5), () -> {
      var now = jobs.find(org, d.id()).orElseThrow();
      assertThat(now.status()).isEqualTo(Status.QUEUED);
      assertThat(now.attempts()).isEqualTo(1);
      return now;
    });
    assertThat(queued.error()).isEqualTo(PolicyIndexer.UNAVAILABLE);
    assertThat(queued.notBefore()).isEqualTo(clock.instant().plusSeconds(30));
    assertThat(index.calls.get()).as("waits for its time").isEqualTo(1);

    clock.advance(Duration.ofSeconds(31));
    indexer.tell(new PolicyIndexer.Wake());
    var failed = awaitStatus(d, Status.FAILED);
    assertThat(failed.attempts()).isEqualTo(2);
    assertThat(failed.error()).isEqualTo(PolicyIndexer.UNAVAILABLE);
    assertThat(index.calls.get()).isEqualTo(2);
  }

  @Test
  void aSlowAttemptFailsWithoutRetryAndItsLateResultIsIgnored() throws Exception {
    var gate = new CountDownLatch(1);
    var index = new GatedIndex(gate, 0);
    var d = upload("rules.md", TEXT.getBytes(StandardCharsets.UTF_8));
    clock.advance(Duration.ofSeconds(1)); // claimed in upload order
    var next = upload("next.md", "## Next\nAnother rule.".getBytes(StandardCharsets.UTF_8));
    indexer(index, settings(Duration.ofMillis(300), 500));

    var failed = awaitStatus(d, Status.FAILED);
    assertThat(failed.error()).isEqualTo(PolicyIndexer.TOO_LONG);
    assertThat(failed.attempts()).isEqualTo(1);
    // The stuck thread doesn't stop the queue: the next document is indexed on the indexer's other thread.
    awaitStatus(next, Status.READY);

    gate.countDown();
    Thread.sleep(300);
    assertThat(jobs.find(org, d.id()).orElseThrow().status()).as("the late result is ignored").isEqualTo(Status.FAILED);
    assertThat(jobs.readyPassages(org, "p")).noneMatch(p -> p.documentId().equals(d.id()));
  }

  @Test
  void afterARestartAPreviousIncarnationsResultIsIgnoredAndTheStaleClaimIsPickedUp() throws Exception {
    var gate = new CountDownLatch(1);
    var index = new GatedIndex(gate, 0);
    var d = upload("rules.md", TEXT.getBytes(StandardCharsets.UTF_8));
    jobs.failRecordFailed = true; // recording the timeout hits an unexpected error: the actor restarts
    var s = settings(Duration.ofMillis(300), 500);
    var indexer = indexer(index, s);

    assertThat(index.entered.await(5, TimeUnit.SECONDS)).isTrue();
    UUID firstToken = awaitStatus(d, Status.INDEXING).claimToken();
    Thread.sleep(800); // timeout fires, its record throws, the actor restarts and finds nothing to claim
    gate.countDown(); // the first incarnation's work now finishes...
    Thread.sleep(500);
    var still = jobs.find(org, d.id()).orElseThrow();
    assertThat(still.status()).as("...and its Worked is not recorded").isEqualTo(Status.INDEXING);
    assertThat(still.claimToken()).isEqualTo(firstToken);
    assertThat(jobs.readyRecords.get()).isZero();

    clock.advance(s.staleClaimAfter().plusSeconds(1));
    indexer.tell(new PolicyIndexer.Wake());
    var ready = awaitStatus(d, Status.READY);
    assertThat(ready.attempts()).isEqualTo(2);
  }

  @Test
  void aRemovalDuringIndexingNeverEndsReady() throws Exception {
    var gate = new CountDownLatch(1);
    var index = new GatedIndex(gate, 0);
    var d = upload("rules.md", TEXT.getBytes(StandardCharsets.UTF_8));
    indexer(index, settings(Duration.ofSeconds(5), 500));

    assertThat(index.entered.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(jobs.requestRemoval(org, d.id())).isTrue();
    gate.countDown();

    var removed = awaitStatus(d, Status.REMOVED);
    assertThat(removed.passageCount()).isZero();
    assertThat(jobs.readyPassages(org, "p")).isEmpty();
    assertThat(index.chunkCount(org, d.id().toString())).isZero();
    assertThat(files().get(org.toString(), d.fileKey())).isEmpty();
  }

  @Test
  void removalDeletesPassagesChunksAndFileAndLeavesATombstone() {
    var index = new InMemoryPolicyIndex();
    var d = upload("rules.md", TEXT.getBytes(StandardCharsets.UTF_8));
    var indexer = indexer(index, settings(Duration.ofSeconds(5), 500));
    awaitStatus(d, Status.READY);

    assertThat(jobs.requestRemoval(org, d.id())).isTrue();
    assertThat(jobs.list(org)).as("hidden at once").isEmpty();
    assertThat(jobs.readyPassages(org, "p")).as("never searched again").isEmpty();
    indexer.tell(new PolicyIndexer.Wake());

    var tombstone = awaitStatus(d, Status.REMOVED);
    assertThat(tombstone.fileName()).isEqualTo("rules.md");
    assertThat(jobs.list(org)).isEmpty();
    assertThat(index.chunkCount(org, d.id().toString())).isZero();
    assertThat(files().get(org.toString(), d.fileKey())).isEmpty();
  }

  @Test
  void theSettingsComeFromReferenceConfAndAStaleClaimMustOutliveTheTimeout() {
    var s = KnowledgeSettings.from(com.typesafe.config.ConfigFactory.load());
    assertThat(s.indexTimeout()).isEqualTo(Duration.ofMinutes(5));
    assertThat(s.staleClaimAfter()).isGreaterThan(s.indexTimeout());
    assertThat(s.policyPassagesPerReview()).isEqualTo(RetrieverActor.POLICY_PASSAGES);
    assertThat(com.typesafe.config.ConfigFactory.load()
        .getInt(KnowledgeSettings.INDEXING_DISPATCHER + ".thread-pool-executor.fixed-pool-size")).isBetween(1, 2);
    assertThatThrownBy(() -> new KnowledgeSettings(Duration.ofSeconds(1),
        Duration.ofMinutes(5), Duration.ofMinutes(5), 3, Duration.ofSeconds(30), 500, 4))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
