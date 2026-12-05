package org.enrollcheck.web;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.files.LocalFileStore;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.InMemoryPacketData;

/**
 * The web services in hand-off mode, built by hand on shared in-memory stores: closing one rig and opening another on
 * the same stores is a restart (DR-11). The LLM is the offline one, so the stub packet without its proof of address
 * gets one document request.
 */
final class HandOffRig implements AutoCloseable {

  static final Map<String, String> APPLICANT =
      Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org");

  final InMemoryPacketData data;
  final InMemoryApprovalStore approvals;
  final WebApprover approver = new WebApprover();
  final ReviewService reviews;
  final PacketRepository store;
  final PacketService packets;
  final ApprovalController controller;

  HandOffRig(WebSettings web, InMemoryPacketData data, InMemoryApprovalStore approvals) {
    this.data = data;
    this.approvals = approvals;
    this.reviews = new ReviewService(web, PluginRegistry.fromClasspath(), new OfflineLlmClient(), data, approvals,
        approver);
    this.store = new PacketRepository(data, data, data, new LocalFileStore(web.dataDir()), Clock.systemUTC(),
        approvals, data);
    this.packets = new PacketService(reviews, store, web, new PacketProgress(), approver, null,
        Clock.systemDefaultZone());
    this.controller = new ApprovalController(store, reviews);
  }

  static WebSettings web(Path dir) {
    return new WebSettings(dir, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
  }

  /** Uploads the stub packet without its proof of address; answers its id. */
  String upload() throws Exception {
    var f = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    return packets.create(TestRepos.ORG, "library-card", APPLICANT, Map.of("application_form.md", "application_form"),
        List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(f)))).packetId();
  }

  StoredPacket await(String packetId, Set<PacketStatus> statuses) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    StoredPacket p = store.find(TestRepos.ORG, packetId).orElseThrow();
    while (!statuses.contains(p.status()) && Instant.now().isBefore(until)) {
      Thread.sleep(50);
      p = store.find(TestRepos.ORG, packetId).orElseThrow();
    }
    if (!statuses.contains(p.status())) {
      throw new AssertionError("packet " + packetId + " is " + p.status() + ", not " + statuses);
    }
    return p;
  }

  @Override
  public void close() throws Exception {
    packets.destroy();
    reviews.destroy();
  }
}
