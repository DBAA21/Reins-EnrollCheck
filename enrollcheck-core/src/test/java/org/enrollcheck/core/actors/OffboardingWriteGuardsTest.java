package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.config.KnowledgeSettings;
import org.enrollcheck.core.files.LocalFileStore;
import org.enrollcheck.core.knowledge.ActiveOrganizationKnowledge;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.InMemoryPolicyIndex;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.store.InMemoryPolicyData;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DR-16, spec review finding 1: nothing writes graph data for an organization that is being deleted. The indexer
 * and a review's graph load check right before their write, and StopOrganization answers only once the stopped
 * sessions have terminated.
 */
class OffboardingWriteGuardsTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path dir;

  @Test
  void theIndexerWritesNoChunksForAnOrganizationThatIsBeingDeleted() {
    var jobs = new InMemoryPolicyData();
    var index = new InMemoryPolicyIndex();
    var files = new LocalFileStore(dir);
    OrgId deleting = OrgId.random();
    OrgId active = OrgId.random();
    var settings = new KnowledgeSettings(Duration.ofMillis(50), Duration.ofSeconds(10), Duration.ofSeconds(70), 2,
        Duration.ofMillis(10), 500, 5);
    for (OrgId org : java.util.List.of(deleting, active)) {
      files.put(org.toString(), "knowledge/d/rules.md", PolicyIndexerTest.TEXT.getBytes(StandardCharsets.UTF_8));
    }
    var dDeleting = PolicyDocument.queued(UUID.randomUUID(), deleting, "p", "rules.md", "knowledge/d/rules.md", 10,
        Instant.now(), "n");
    var dActive = PolicyDocument.queued(UUID.randomUUID(), active, "p", "rules.md", "knowledge/d/rules.md", 10,
        Instant.now(), "n");
    jobs.add(dDeleting);
    jobs.add(dActive);
    testKit.spawn(PolicyIndexer.create(jobs, index, files, settings, Clock.systemUTC(), Duration.ofMillis(10),
        org -> !org.equals(deleting)));
    DurableFixture.eventually(() -> jobs.find(active, dActive.id()).orElseThrow().status()
        == PolicyDocument.Status.READY && jobs.find(deleting, dDeleting.id()).orElseThrow().status()
        == PolicyDocument.Status.FAILED);
    assertThat(index.chunkCount(deleting, dDeleting.id().toString())).isZero();
    assertThat(index.remaining(deleting)).isZero();
    assertThat(index.chunkCount(active, dActive.id().toString())).isPositive();
    assertThat(jobs.find(deleting, dDeleting.id()).orElseThrow().error()).isEqualTo(PolicyIndexer.DELETING);
  }

  @Test
  void aReviewsGraphLoadIsRefusedForAnOrganizationThatIsBeingDeleted() {
    var loads = new AtomicInteger();
    AtomicBoolean deleting = new AtomicBoolean();
    var memory = new InMemoryKnowledgeStore(new FakePlugin());
    var inner = new org.enrollcheck.core.knowledge.KnowledgeStore() {
      @Override
      public void loadPacket(OrgId orgId, org.enrollcheck.api.model.Packet packet, Set<String> applicable) {
        loads.incrementAndGet();
        memory.loadPacket(orgId, packet, applicable);
      }

      @Override
      public java.util.List<org.enrollcheck.core.knowledge.ScoredPassage> passagesFor(String pluginId,
          Set<String> ids) {
        return memory.passagesFor(pluginId, ids);
      }

      @Override
      public java.util.List<org.enrollcheck.core.knowledge.ScoredPassage> search(String pluginId, String text, int k) {
        return memory.search(pluginId, text, k);
      }

      @Override
      public java.util.List<org.enrollcheck.core.knowledge.ScoredPassage> neighbors(String pluginId, String chunkId) {
        return memory.neighbors(pluginId, chunkId);
      }

      @Override
      public java.util.List<org.enrollcheck.core.knowledge.GraphRow> query(
          org.enrollcheck.core.knowledge.NamedQuery query, java.util.Map<String, Object> params) {
        return memory.query(query, params);
      }
    };
    var store = new ActiveOrganizationKnowledge(inner, org -> !deleting.get());
    var packet = TestPackets.packet("p1").document("d1", "request_form", "Holder: A").build();
    store.loadPacket(OrgId.random(), packet, Set.of());
    assertThat(loads).hasValue(1);
    deleting.set(true);
    assertThatThrownBy(() -> store.loadPacket(OrgId.random(), packet, Set.of()))
        .isInstanceOf(ActiveOrganizationKnowledge.OrganizationNotActiveException.class);
    assertThat(loads).as("never reached the graph").hasValue(1);
    assertThat(store.passagesFor(FakePlugin.ID, Set.of())).isEqualTo(inner.passagesFor(FakePlugin.ID, Set.of()));
  }

  /** The first call never answers (the running review); later ones answer at once. */
  static final class FirstCallHangs implements LlmClient {
    final FakeLlmClient inner = new FakeLlmClient().otherwise(req -> ReviewerScripts.submitNothing());
    final AtomicInteger calls = new AtomicInteger();

    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      return calls.incrementAndGet() == 1 ? new CompletableFuture<>() : inner.complete(request);
    }

    @Override
    public String model() {
      return inner.model();
    }
  }

  @Test
  void stopOrganizationAnswersOnlyOnceItsSessionsHaveTerminated() {
    var llm = new FirstCallHangs();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(dir, "sessions.max-concurrent = 4"));
    OrgId a = OrgId.random();
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    harness.supervisor().tell(ReviewSupervisor.SubmitPacket.of(a,
        TestPackets.packet("a1").document("d1", "request_form", "Holder: A").build(), ReviewConfig.LLM_ONLY,
        probe.getRef()));
    DurableFixture.eventually(() -> llm.calls.get() == 1);
    for (int round = 0; round < 5; round++) {
      var stopped = testKit.<Integer>createTestProbe();
      harness.supervisor().tell(new ReviewSupervisor.StopOrganization(a, stopped.getRef()));
      int n = stopped.receiveMessage(Duration.ofSeconds(5));
      // Asked right after the answer: no session of the organization is still alive.
      var active = testKit.<Integer>createTestProbe();
      harness.supervisor().tell(new ReviewSupervisor.ActiveSessions(active.getRef()));
      assertThat(active.receiveMessage(Duration.ofSeconds(5))).as("round " + round + ", stopped " + n).isZero();
    }
  }
}
