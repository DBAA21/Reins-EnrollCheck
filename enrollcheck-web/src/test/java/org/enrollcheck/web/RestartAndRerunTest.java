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

  private static StoredPacket await(PacketStore store, String id) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    StoredPacket p = store.find(id).orElseThrow();
    // With the auto-reject approver a packet passes through Needs approval on its way to Done.
    while ((p.status() == PacketStatus.REVIEWING || p.status() == PacketStatus.NEEDS_APPROVAL)
        && Instant.now().isBefore(until)) {
      Thread.sleep(50);
      p = store.find(id).orElseThrow();
    }
    return p;
  }

  @Test
  void aRestartKeepsFinishedPacketsAndFailsTheOnesItCutOff() throws Exception {
    var types = Map.of("application_form.md", "application_form");
    // A finished review.
    var offline = new ReviewService(web(), PluginRegistry.fromClasspath(), new OfflineLlmClient(), new AutoRejectApprover());
    var store1 = new PacketStore(web());
    var service1 = new PacketService(offline, store1, web());
    var done = await(store1, service1.create("library-card", APPLICANT, types, form()).packetId());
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
    var hanging = new ReviewService(web(), PluginRegistry.fromClasspath(), silent, new AutoRejectApprover());
    var store2 = new PacketStore(web());
    var cut = new PacketService(hanging, store2, web()).create("library-card", APPLICANT, types, form());
    assertThat(store2.find(cut.packetId()).orElseThrow().status()).isEqualTo(PacketStatus.REVIEWING);

    // A packet that was waiting for a decision when the server stopped.
    var waiting = store2.find(cut.packetId()).orElseThrow().waitingForApproval("s-gone", "/nowhere.jsonl", Map.of())
        .withStatus(PacketStatus.NEEDS_APPROVAL);
    var waitingCopy = new StoredPacket("p-waiting", waiting.pluginId(), waiting.applicant(), waiting.asOfDate(),
        waiting.documents(), waiting.createdAt(), PacketStatus.NEEDS_APPROVAL, "s-gone", "/nowhere.jsonl", null,
        waiting.reviewStartedAt(), Map.of(), null);
    store2.save(waitingCopy);

    // The server starts again.
    var restarted = new PacketStore(web());
    var wasWaiting = restarted.find("p-waiting").orElseThrow();
    assertThat(wasWaiting.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(wasWaiting.sessionId()).as("the audit log stays linked").isEqualTo("s-gone");
    assertThat(restarted.all()).extracting(StoredPacket::packetId).contains(done.packetId(), cut.packetId());
    assertThat(restarted.find(done.packetId()).orElseThrow().status()).isEqualTo(PacketStatus.DONE);
    assertThat(restarted.report(done.packetId())).hasValueSatisfying(r -> assertThat(r.findings()).hasSize(1));
    var failed = restarted.find(cut.packetId()).orElseThrow();
    assertThat(failed.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(failed.error()).isEqualTo(PacketStore.RESTARTED);
    assertThat(Files.readString(restarted.folder(cut.packetId()).resolve("packet.json"))).contains("\"FAILED\"");
    hanging.destroy();

    // Retry works: the failed packet is reviewed again as a new entry, and both stay listed (FR-26).
    var again = new ReviewService(web(), PluginRegistry.fromClasspath(), new OfflineLlmClient(), new AutoRejectApprover());
    var service3 = new PacketService(again, restarted, web());
    var rerun = service3.rerun(cut.packetId());
    assertThat(rerun.packetId()).isNotEqualTo(cut.packetId());
    assertThat(rerun.rerunOf()).isEqualTo(cut.packetId());
    var finished = await(restarted, rerun.packetId());
    assertThat(finished.status()).isEqualTo(PacketStatus.DONE);
    assertThat(finished.rerunOf()).isEqualTo(cut.packetId());
    assertThat(finished.documents()).extracting(StoredPacket.StoredDocument::typeId).containsExactly("application_form");
    assertThat(restarted.all()).extracting(StoredPacket::packetId).contains(cut.packetId(), rerun.packetId());
    assertThat(restarted.report(rerun.packetId()).orElseThrow().sessionId())
        .isNotEqualTo(failed.sessionId());

    // A packet still under review can't be run again.
    var busy = new ReviewService(web(), PluginRegistry.fromClasspath(), silent, new AutoRejectApprover());
    var service4 = new PacketService(busy, restarted, web());
    var running = service4.create("library-card", APPLICANT, types, form());
    assertThatThrownBy(() -> service4.rerun(running.packetId())).isInstanceOf(ConflictException.class);
    service3.destroy();
    again.destroy();
    busy.destroy();
  }
}
