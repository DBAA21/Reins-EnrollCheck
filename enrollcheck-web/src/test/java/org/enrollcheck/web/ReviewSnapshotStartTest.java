package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.RequirementOverride;
import org.enrollcheck.core.store.RequirementStore;
import org.enrollcheck.core.store.ReviewSnapshot;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DECISIONS "Lines S and R" (owner decision 1): the organization's knowledge and requirement changes are read before
 * a packet is created. When that read fails, the upload is answered 503 (StoreUnavailableException) and nothing is
 * written: no packet, no file, no review, no model call.
 */
class ReviewSnapshotStartTest {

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

  /** A requirement store whose snapshot read fails, like a database that went away. */
  static final class Broken implements RequirementStore {
    final AtomicInteger reads = new AtomicInteger();

    @Override
    public List<RequirementOverride> active(OrgId orgId, String pluginId) {
      throw new StoreUnavailableException("down", null);
    }

    @Override
    public Optional<RequirementOverride> find(OrgId orgId, UUID id) {
      throw new StoreUnavailableException("down", null);
    }

    @Override
    public Saved add(NewAddition addition) {
      throw new StoreUnavailableException("down", null);
    }

    @Override
    public Saved tighten(NewTightening tightening, Predicate<RequirementOverride> superseded) {
      throw new StoreUnavailableException("down", null);
    }

    @Override
    public boolean remove(OrgId orgId, UUID id, String removedBy) {
      throw new StoreUnavailableException("down", null);
    }

    @Override
    public ReviewSnapshot snapshot(OrgId orgId, String pluginId) {
      reads.incrementAndGet();
      throw new IllegalStateException("connection reset");
    }
  }

  @Test
  void aFailedSnapshotReadAnswers503AndWritesNothing() throws Exception {
    var web = new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 10_000_000, 50_000_000);
    var stores = new InMemoryPacketData();
    var llm = new ReviewKnowledgeStartTest.Counting();
    reviews = new ReviewService(web, PluginRegistry.fromClasspath(), llm, new AutoRejectApprover(), stores);
    var store = TestRepos.repository(web, stores);
    var broken = new Broken();
    packets = new PacketService(reviews, store, web, new PacketProgress(), new WebApprover(), null,
        UploadScanner.NONE, java.time.Clock.systemUTC(), null, new RequirementRepository(broken, reviews));
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");

    assertThatThrownBy(() -> packets.create(TestRepos.ORG, "library-card",
        Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org"),
        Map.of("application_form.md", "application_form"),
        List.of(new PacketService.Upload("application_form.md", Files.readAllBytes(form)))))
        .isInstanceOf(StoreUnavailableException.class);

    assertThat(broken.reads.get()).isEqualTo(1);
    assertThat(store.packets(TestRepos.ORG)).isEmpty();
    Path orgFiles = data.resolve(TestRepos.ORG.toString());
    assertThat(!Files.exists(orgFiles) || Files.list(orgFiles).findAny().isEmpty()).as("no file written").isTrue();
    Thread.sleep(200);
    assertThat(llm.calls.get()).isZero();
  }
}
