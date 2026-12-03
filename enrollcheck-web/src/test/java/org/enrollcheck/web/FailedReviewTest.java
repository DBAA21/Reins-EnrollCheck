package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.llm.LlmCallException;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-23 and UI-12 behind the web layer: a failing LLM ends the packet FAILED with a message, never a hang. */
class FailedReviewTest {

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

  @Test
  void aFailingLlmEndsThePacketFailedWithAMessage() throws Exception {
    var web = new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
    LlmClient failing = new LlmClient() {
      @Override
      public CompletionStage<LlmResponse> complete(LlmRequest request) {
        return CompletableFuture.failedFuture(new LlmCallException(LlmCallException.Kind.INVALID_REQUEST, "scripted failure"));
      }

      @Override
      public String model() {
        return "failing-fake";
      }
    };
    reviews = new ReviewService(web, PluginRegistry.fromClasspath(), failing, new AutoRejectApprover());
    var store = new PacketStore(web);
    packets = new PacketService(reviews, store, web);
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");

    var created = packets.create("library-card",
        Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org"),
        Map.of("application_form.md", "application_form"),
        List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(form))));
    assertThat(created.status()).isEqualTo(PacketStatus.REVIEWING);

    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    StoredPacket p = created;
    while (p.status() == PacketStatus.REVIEWING && Instant.now().isBefore(until)) {
      Thread.sleep(100);
      p = store.find(created.packetId()).orElseThrow();
    }
    assertThat(p.status()).isEqualTo(PacketStatus.FAILED);
    // UI-12: plain words for staff; the technical cause ("scripted failure") stays in the logs.
    assertThat(p.error()).isEqualTo(PacketService.STOPPED).doesNotContain("scripted failure");
    assertThat(store.report(created.packetId())).hasValueSatisfying(r -> assertThat(r.status().name()).isEqualTo("FAILED"));
    assertThat(Files.readString(store.folder(created.packetId()).resolve("packet.json"))).contains("\"FAILED\"");
  }
}
