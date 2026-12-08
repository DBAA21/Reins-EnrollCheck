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
 * Review finding 2 and 13, owner decision 1 (lines S and R): when the organization's knowledge can't be loaded, the
 * upload is answered 503 and nothing is written; when the checklist's shared regulations aren't in the knowledge
 * store, the review doesn't start: the packet ends Failed with "The review could not start", never stuck Reviewing.
 * No model is called either way.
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

  /**
   * The production path (DECISIONS "Lines S and R", owner decision 1): the organization's policies are read with its
   * requirement changes before the packet is created, so a failed policy read answers 503 (StoreUnavailableException)
   * and leaves nothing behind: no packet, no file, no model call.
   */
  @Test
  void aKnowledgeStoreFailureAnswers503AndWritesNothing() throws Exception {
    var llm = new Counting();
    var web = new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
    var stores = new InMemoryPacketData();
    var broken = new Broken();
    reviews = new ReviewService(web, PluginRegistry.fromClasspath(), llm, new AutoRejectApprover(), stores, stores,
        KnowledgeBackend.memory(), broken);
    var store = TestRepos.repository(web, stores);
    packets = new PacketService(reviews, store, web, new PacketProgress(), new WebApprover(), null,
        UploadScanner.NONE, java.time.Clock.systemUTC(), null,
        new RequirementRepository(new PoliciesThen(broken), reviews));
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");

    org.assertj.core.api.Assertions.assertThatThrownBy(() -> packets.create(TestRepos.ORG, "library-card",
        Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org"),
        Map.of("application_form.md", "application_form"),
        List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(form)))))
        .isInstanceOf(StoreUnavailableException.class);

    assertThat(store.packets(TestRepos.ORG)).isEmpty();
    Path orgFiles = data.resolve(TestRepos.ORG.toString());
    assertThat(!Files.exists(orgFiles) || Files.list(orgFiles).findAny().isEmpty()).as("no file written").isTrue();
    Thread.sleep(200);
    assertThat(llm.calls.get()).isZero();
  }

  /**
   * A requirement store whose snapshot reads the policies first, as the production stores do in one transaction; with
   * {@link Broken} that read fails. Its other calls aren't used here.
   */
  static final class PoliciesThen implements org.enrollcheck.core.store.RequirementStore {
    private final PolicyStore policies;

    PoliciesThen(PolicyStore policies) {
      this.policies = policies;
    }

    @Override
    public org.enrollcheck.core.store.ReviewSnapshot snapshot(OrgId orgId, String pluginId) {
      return new org.enrollcheck.core.store.ReviewSnapshot(policies.snapshot(orgId, pluginId),
          org.enrollcheck.core.requirements.OrgRequirements.NONE);
    }

    @Override
    public List<org.enrollcheck.core.store.RequirementOverride> active(OrgId orgId, String pluginId) {
      return List.of();
    }

    @Override
    public Optional<org.enrollcheck.core.store.RequirementOverride> find(OrgId orgId, UUID id) {
      return Optional.empty();
    }

    @Override
    public Saved add(NewAddition addition) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Saved tighten(NewTightening tightening,
        java.util.function.Predicate<org.enrollcheck.core.store.RequirementOverride> superseded) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean remove(OrgId orgId, UUID id, String removedBy) {
      return false;
    }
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
