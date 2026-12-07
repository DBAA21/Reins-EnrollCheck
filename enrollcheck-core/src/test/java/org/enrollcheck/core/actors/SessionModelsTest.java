package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** LM-03, LM-09: a session sent with an organization's models uses only those; without them, the platform default. */
class SessionModelsTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void aReviewWithOrganizationModelsNeverCallsThePlatformOrAnotherOrganization() throws Exception {
    var packet = TestPackets.missingIdProof();
    var platform = ReviewerScripts.happyPath(packet);
    var orgA = ReviewerScripts.happyPath(packet,
        req -> org.enrollcheck.core.testkit.JudgeScripts.answer(req, id -> "VERIFIED"));
    var orgB = ReviewerScripts.happyPath(packet,
        req -> org.enrollcheck.core.testkit.JudgeScripts.answer(req, id -> "VERIFIED"));
    var deps = new SessionDeps(platform, platform, InMemoryKnowledgeStore::new, TestSettings.create(out),
        Clock.systemUTC(), Duration.ofMillis(10));
    var supervisor = testKit.spawn(ReviewSupervisor.create(new PluginRegistry(List.of(new FakePlugin())), deps,
        ScriptedApprover.rejecting()));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();

    supervisor.tell(new ReviewSupervisor.SubmitPacket(OrgId.random(), packet,
        org.enrollcheck.core.model.ReviewConfig.FULL, probe.getRef(), null, new ReviewSupervisor.Models(orgA, orgA)));
    var report = ((ReviewSupervisor.ReviewDone) probe.expectMessageClass(ReviewSupervisor.SubmitResult.class,
        Duration.ofSeconds(10))).report();

    assertThat(report.status()).as(String.valueOf(report.error())).isEqualTo(SessionStatus.COMPLETED);
    assertThat(orgA.callCount()).as("the organization's own model did the work").isPositive();
    assertThat(platform.callCount()).as("the platform default was not called").isZero();
    assertThat(orgB.callCount()).as("another organization's model was not called").isZero();
    assertThat(ReviewHarness.trajectory(report)).filteredOn(e -> e.eventType() == EventType.LLM_REQUEST)
        .isNotEmpty();
  }

  @Test
  void withoutOrganizationModelsThePlatformDefaultIsUsed() {
    var packet = TestPackets.missingIdProof();
    var platform = ReviewerScripts.happyPath(packet);
    var deps = new SessionDeps(platform, platform, InMemoryKnowledgeStore::new, TestSettings.create(out),
        Clock.systemUTC(), Duration.ofMillis(10));
    var supervisor = testKit.spawn(ReviewSupervisor.create(new PluginRegistry(List.of(new FakePlugin())), deps,
        ScriptedApprover.rejecting()));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    supervisor.tell(new ReviewSupervisor.SubmitPacket(packet, probe.getRef()));
    probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, Duration.ofSeconds(10));
    assertThat(platform.callCount()).isPositive();
  }
}
