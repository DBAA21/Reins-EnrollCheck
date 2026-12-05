package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** UI-04 over a real HTTP connection: the phase on the stream changes within 2 s of the session. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveProgressTest {

  @TempDir static Path data;

  /** Holds the Judge's call until the test releases it. */
  static final CompletableFuture<Void> GATE = new CompletableFuture<>();

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
  }

  @TestConfiguration
  static class GatedLlm {
    @Bean
    @Primary
    ReviewService gatedReviewService(WebSettings web, org.enrollcheck.core.store.InMemoryPacketData data) {
      LlmClient offline = new OfflineLlmClient();
      LlmClient gated = new LlmClient() {
        @Override
        public CompletionStage<LlmResponse> complete(LlmRequest request) {
          return request.purpose() == Purpose.JUDGE ? GATE.thenCompose(x -> offline.complete(request))
              : offline.complete(request);
        }

        @Override
        public String model() {
          return offline.model();
        }
      };
      return new ReviewService(web, PluginRegistry.fromClasspath(), gated, new AutoRejectApprover(), data);
    }
  }

  @LocalServerPort int port;

  @Autowired PacketService packets;
  @Autowired org.enrollcheck.core.store.UserStore users;

  @Test
  void thePhaseOnTheStreamFollowsTheReview() throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    var created = packets.create(users.findByEmail("dana@example.org").orElseThrow().orgId(), "library-card",
        Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org"),
        Map.of("application_form.md", "application_form"),
        List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(form))));

    var client = HttpClient.newBuilder().cookieHandler(new java.net.CookieManager()).build();
    var login = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/login"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"dana@example.org\",\"password\":\"test-only-seed-password\"}")).build(),
        HttpResponse.BodyHandlers.ofString());
    assertThat(login.statusCode()).isEqualTo(200);
    var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/packets/"
        + created.packetId() + "/events")).timeout(Duration.ofSeconds(30)).build();
    HttpResponse<java.util.stream.Stream<String>> response = client.send(request, HttpResponse.BodyHandlers.ofLines());
    assertThat(response.headers().firstValue("content-type").orElse("")).startsWith("text/event-stream");
    Iterator<String> lines = response.body().iterator();

    List<String> phases = new ArrayList<>();
    while (!phases.contains("DOUBLE_CHECKING")) {
      readPhase(lines, phases);
    }
    long released = System.nanoTime();
    GATE.complete(null);
    while (!phases.contains("DONE")) {
      readPhase(lines, phases);
    }
    assertThat(Duration.ofNanos(System.nanoTime() - released)).isLessThan(Duration.ofSeconds(2));
    assertThat(phases.get(phases.size() - 1)).isEqualTo("DONE");
    // The stream ends after DONE: only the event's closing blank line is left.
    List<String> rest = new ArrayList<>();
    lines.forEachRemaining(rest::add);
    assertThat(rest).as("the stream ends after DONE").allMatch(String::isBlank);
  }

  private static void readPhase(Iterator<String> lines, List<String> phases) {
    while (lines.hasNext()) {
      String line = lines.next();
      if (line.startsWith("data:")) {
        String phase = line.replaceAll(".*\"phase\"\\s*:\\s*\"([A-Z_]+)\".*", "$1");
        phases.add(phase);
        return;
      }
    }
    throw new AssertionError("the stream ended; phases seen: " + phases);
  }
}
