package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.knowledge.IngestStatus;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.InMemoryPolicyIndex;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.InMemoryPolicyData;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyPassage;
import org.enrollcheck.core.store.PolicyStore;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Review finding 2 and 13: when the organization's knowledge can't be loaded, or the checklist's shared regulations
 * aren't in the knowledge store, the review doesn't start: the packet ends Failed with "The review could not start",
 * never stuck Reviewing, and no model is called.
 */
class ReviewKnowledgeStartTest {

  @TempDir Path data;

  private ReviewService reviews;
  private PacketService packets;

  @AfterEach
  void stop() throws Exception {
    if (packets != null) {
      packets.destroy();
    }
    if (reviews != null) {
      reviews.destroy();
    }
  }

  /** The offline model, counting its calls. */
  static final class Counting implements LlmClient {
    final AtomicInteger calls = new AtomicInteger();
    final OfflineLlmClient offline = new OfflineLlmClient();

    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      calls.incrementAndGet();
      return offline.complete(request);
    }

    @Override
    public String model() {
      return "counting";
    }
  }

  /** A policy store whose reads fail, like a database that went away. */
  static final class Broken implements PolicyStore {
    @Override
    public void add(PolicyDocument document) {}

    @Override
    public List<PolicyDocument> list(OrgId orgId) {
      throw new StoreUnavailableException("down", null);
    }

    @Override
    public Optional<PolicyDocument> find(OrgId orgId, UUID documentId) {
      throw new StoreUnavailableException("down", null);
    }

    @Override
    public boolean requestRemoval(OrgId orgId, UUID documentId) {
      return false;
    }

    @Override
    public List<PolicyPassage> readyPassages(OrgId orgId, String pluginId) {
      throw new StoreUnavailableException("down", null);
    }
  }

  StoredPacket review(KnowledgeBackend backend, PolicyStore policies, LlmClient llm) throws Exception {
    var web = new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
    var stores = new InMemoryPacketData();
    reviews = new ReviewService(web, PluginRegistry.fromClasspath(), llm, new AutoRejectApprover(), stores, stores,
        backend, policies);
    var store = TestRepos.repository(web, stores);
    packets = new PacketService(reviews, store, web);
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    var created = packets.create(TestRepos.ORG, "library-card",
        Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org"),
        Map.of("application_form.md", "application_form"),
        List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(form))));
    Instant until = Instant.now().plus(Duration.ofSeconds(20));
    StoredPacket p = created;
    while ((p.status() == PacketStatus.REVIEWING || p.status() == PacketStatus.UPLOADED) && Instant.now().isBefore(until)) {
      Thread.sleep(50);
      p = store.find(TestRepos.ORG, created.packetId()).orElseThrow();
    }
    return p;
  }

  @Test
  void aKnowledgeStoreFailureEndsThePacketFailedBeforeAnyModelCall() throws Exception {
    var llm = new Counting();
    StoredPacket p = review(KnowledgeBackend.memory(), new Broken(), llm);
    assertThat(p.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(p.error()).isEqualTo(PacketService.NOT_STARTED);
    assertThat(llm.calls.get()).isZero();
  }

  @Test
  void sharedRegulationsThatAreNotIngestedEndThePacketFailedBeforeAnyModelCall() throws Exception {
    var llm = new Counting();
    var notIngested = new KnowledgeBackend("neo4j", InMemoryKnowledgeStore::new, new InMemoryPolicyIndex(),
        plugin -> IngestStatus.NONE, () -> { });
    StoredPacket p = review(notIngested, new InMemoryPolicyData(), llm);
    assertThat(p.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(p.error()).isEqualTo(PacketService.NOT_STARTED);
    assertThat(llm.calls.get()).isZero();
  }

  @Test
  void withWorkingKnowledgeTheReviewRuns() throws Exception {
    var llm = new Counting();
    StoredPacket p = review(KnowledgeBackend.memory(), new InMemoryPolicyData(), llm);
    assertThat(p.status()).isNotEqualTo(PacketStatus.FAILED);
    assertThat(llm.calls.get()).isPositive();
  }
}
