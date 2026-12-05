package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-25: packets and reports survive a restart, a cut-off review shows Failed; FR-26: a rerun is a new entry. */
class RestartAndRerunTest {

  @TempDir Path data;

  private static final Map<String, String> APPLICANT =
      Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org");

  private WebSettings web() {
    return new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
  }

  private static List<PacketService.Upload> form() throws Exception {
    var f = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    return List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(f)));
  }

  private static StoredPacket await(PacketRepository store, String id) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    StoredPacket p = store.find(TestRepos.ORG, id).orElseThrow();
    // With the auto-reject approver a packet passes through Needs approval on its way to Done.
    while ((p.status() == PacketStatus.REVIEWING || p.status() == PacketStatus.NEEDS_APPROVAL)
        && Instant.now().isBefore(until)) {
      Thread.sleep(50);
      p = store.find(TestRepos.ORG, id).orElseThrow();
    }
    return p;
  }

  /**
   * FR-25 with the stores: a "restart" is a new PacketService over the same stores (PostgreSQL in production, one
   * in-memory store here). Packets live in the store, not in files.
   */
  @Test
  void aRestartKeepsFinishedPacketsAndFailsTheOnesItCutOff() throws Exception {
    var types = Map.of("application_form.md", "application_form");
    var data = new InMemoryPacketData();
    var store = TestRepos.repository(web(), data);
    // A finished review.
    var offline = new ReviewService(web(), PluginRegistry.fromClasspath(), new OfflineLlmClient(),
        new AutoRejectApprover(), data);
    var service1 = new PacketService(offline, store, web());
    var done = await(store, service1.create(TestRepos.ORG, "library-card", APPLICANT, types, form()).packetId());
    assertThat(done.status()).isEqualTo(PacketStatus.DONE);
    service1.destroy();
    offline.destroy();

    // A review the "restart" cuts off: its LLM never answers, and the server stops without shutting down cleanly.
    LlmClient silent = new LlmClient() {
      @Override
      public CompletionStage<LlmResponse> complete(LlmRequest request) {
        return new CompletableFuture<>();
      }

      @Override
      public String model() {
        return "silent";
      }
    };
    var hanging = new ReviewService(web(), PluginRegistry.fromClasspath(), silent, new AutoRejectApprover(), data);
    var cut = new PacketService(hanging, store, web()).create(TestRepos.ORG, "library-card", APPLICANT, types, form());
    assertThat(store.find(TestRepos.ORG, cut.packetId()).orElseThrow().status()).isEqualTo(PacketStatus.REVIEWING);

    // A packet that was waiting for a decision when the server stopped.
    var waiting = store.find(TestRepos.ORG, cut.packetId()).orElseThrow()
        .waitingForApproval("00000000-0000-0000-0000-00000000600e", "audit:gone", Map.of())
        .withStatus(PacketStatus.NEEDS_APPROVAL);
    String waitingId = java.util.UUID.randomUUID().toString();
    var waitingCopy = new StoredPacket(waitingId, waiting.pluginId(), waiting.applicant(), waiting.asOfDate(),
        waiting.documents(), waiting.createdAt(), PacketStatus.NEEDS_APPROVAL, waiting.sessionId(), "audit:gone", null,
        waiting.reviewStartedAt(), Map.of(), null, TestRepos.ORG.toString());
    store.save(waitingCopy);

    // The server starts again: a new PacketService over the same stores sweeps cut-off reviews.
    var again = new ReviewService(web(), PluginRegistry.fromClasspath(), new OfflineLlmClient(),
        new AutoRejectApprover(), data);
    var service3 = new PacketService(again, store, web());
    var wasWaiting = store.find(TestRepos.ORG, waitingId).orElseThrow();
    assertThat(wasWaiting.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(wasWaiting.sessionId()).as("the audit log stays linked").isEqualTo(waiting.sessionId());
    assertThat(store.packets(TestRepos.ORG)).extracting(StoredPacket::packetId)
        .contains(done.packetId(), cut.packetId());
    assertThat(store.find(TestRepos.ORG, done.packetId()).orElseThrow().status()).isEqualTo(PacketStatus.DONE);
    assertThat(store.report(TestRepos.ORG, done.packetId())).hasValueSatisfying(r -> assertThat(r.findings()).hasSize(1));
    var failed = store.find(TestRepos.ORG, cut.packetId()).orElseThrow();
    assertThat(failed.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(failed.error()).isEqualTo(PacketRepository.RESTARTED);
    hanging.destroy();

    // Retry works: the failed packet is reviewed again as a new entry, and both stay listed (FR-26).
    var rerun = service3.rerun(TestRepos.ORG, cut.packetId());
    assertThat(rerun.packetId()).isNotEqualTo(cut.packetId());
    assertThat(rerun.rerunOf()).isEqualTo(cut.packetId());
    var finished = await(store, rerun.packetId());
    assertThat(finished.status()).isEqualTo(PacketStatus.DONE);
    assertThat(finished.rerunOf()).isEqualTo(cut.packetId());
    assertThat(finished.documents()).extracting(StoredPacket.StoredDocument::typeId).containsExactly("application_form");
    assertThat(store.packets(TestRepos.ORG)).extracting(StoredPacket::packetId)
        .contains(cut.packetId(), rerun.packetId());
    assertThat(store.report(TestRepos.ORG, rerun.packetId()).orElseThrow().sessionId())
        .isNotEqualTo(failed.sessionId());

    // A packet still under review can't be run again.
    var busy = new ReviewService(web(), PluginRegistry.fromClasspath(), silent, new AutoRejectApprover(), data);
    var service4 = new PacketService(busy, store, web());
    var running = service4.create(TestRepos.ORG, "library-card", APPLICANT, types, form());
    assertThatThrownBy(() -> service4.rerun(TestRepos.ORG, running.packetId())).isInstanceOf(ConflictException.class);
    service3.destroy();
    again.destroy();
    busy.destroy();
  }
}
