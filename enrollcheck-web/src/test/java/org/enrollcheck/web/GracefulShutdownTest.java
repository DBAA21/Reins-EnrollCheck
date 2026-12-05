package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DR-06: when the server shuts down, no packet is left Reviewing: a review still running is marked Failed with
 * Try again, and a packet submitted after the shutdown began is refused, not started.
 */
class GracefulShutdownTest {

  @TempDir Path data;

  /** A model that never answers, so the review is still running when the server stops. */
  private static final LlmClient SILENT = new LlmClient() {
    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      return new CompletableFuture<>();
    }

    @Override
    public String model() {
      return "silent";
    }
  };

  @Test
  void noSessionIsLeftReviewingAndNewReviewsAreRefused() throws Exception {
    var web = new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
    var stores = new InMemoryPacketData();
    var store = TestRepos.repository(web, stores);
    var reviews = new ReviewService(web, PluginRegistry.fromClasspath(), SILENT, new AutoRejectApprover(), stores);
    // Spring's shutdown hook drives the order, never a parallel Akka hook (that would stop the system first).
    assertThat(reviews.akkaShutdownHookEnabled()).isFalse();
    var packets = new PacketService(reviews, store, web);
    byte[] form = Files.readAllBytes(Path.of("..", "plugin-stub", "samples", "missing-address",
        "application_form.md"));
    var running = packets.create(TestRepos.ORG, "library-card",
        Map.of("applicantName", "Riley Sample", "residency", "local", "email", "r@example.org"),
        Map.of("application_form.md", "application_form"),
        List.of(new PacketService.Upload("application_form.md", form)));
    assertThat(store.find(TestRepos.ORG, running.packetId()).orElseThrow().status())
        .isEqualTo(PacketStatus.REVIEWING);

    packets.destroy();  // what Spring calls first when the server stops

    var after = store.find(TestRepos.ORG, running.packetId()).orElseThrow();
    assertThat(after.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(after.error()).isEqualTo(PacketService.SERVER_STOPPED);
    assertThat(store.withStatus(List.of(PacketStatus.UPLOADED, PacketStatus.REVIEWING, PacketStatus.NEEDS_APPROVAL)))
        .as("nothing left looking busy").isEmpty();

    // The review system takes nothing new while it goes down.
    var late = org.enrollcheck.core.packet.PacketAssembler.assemble(java.util.UUID.randomUUID().toString(),
        "library-card", java.time.LocalDate.now(), Map.of("applicantName", "R", "residency", "local",
            "email", "r@example.org"),
        List.of(new org.enrollcheck.core.packet.PacketAssembler.DocumentContent("d1", "application_form",
            "application_form.md", form)));
    var result = reviews.submit(TestRepos.ORG, late).toCompletableFuture().get(10, TimeUnit.SECONDS);
    assertThat(result).isInstanceOfSatisfying(ReviewSupervisor.Rejected.class,
        r -> assertThat(r.reason()).isEqualTo(ReviewSupervisor.SHUTTING_DOWN));
    reviews.destroy();
  }
}
