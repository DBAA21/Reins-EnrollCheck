package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.enrollcheck.core.action.ActionExecutor;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-18 and NFR-01: only an APPROVED action runs, once, into the outbox. */
class SessionExecutionTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  private ReviewReport review(Approver approver) {
    var packet = TestPackets.missingIdProof();
    return new ReviewHarness(testKit, new FakePlugin(), ReviewerScripts.happyPath(packet), approver,
        TestSettings.create(out)).review(packet);
  }

  private List<Path> outbox() throws Exception {
    Path dir = out.resolve("outbox");
    if (!Files.exists(dir)) {
      return List.of();
    }
    try (var files = Files.list(dir)) {
      return files.toList();
    }
  }

  @Test
  void approvingAReminderCreatesOneOutboxFileAndOneExecutedEvent() throws Exception {
    var report = review(ScriptedApprover.approving());

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(outbox()).singleElement().satisfies(f -> assertThat(Files.readString(f))
        .contains(report.actions().get(0).draft()).contains("Approved by: tester"));
    assertThat(report.actions()).singleElement().satisfies(a -> {
      assertThat(a.status()).isEqualTo(ActionStatus.EXECUTED);
      assertThat(a.outboxFile()).isEqualTo(outbox().get(0).toString());
    });
    List<TrajectoryEvent> events = ReviewHarness.trajectory(report);
    var executed = events.stream().filter(e -> e.eventType() == EventType.ACTION_EXECUTED).toList();
    assertThat(executed).singleElement().satisfies(e -> assertThat(e.payload())
        .containsEntry("actionId", report.actions().get(0).actionId())
        .containsEntry("outboxFile", outbox().get(0).toString()));
    // DR-02: action ids are UUIDs.
    assertThat(java.util.UUID.fromString(report.actions().get(0).actionId())).isNotNull();
    var approved = events.stream().filter(e -> e.eventType() == EventType.APPROVAL_DECIDED).findFirst().orElseThrow();
    assertThat(approved.seq()).isLessThan(executed.get(0).seq());
    assertThat(ApprovalAudit.violations(Path.of(report.trajectoryPath()))).isEmpty();
  }

  @Test
  void rejectedActionWritesNothing() throws Exception {
    var report = review(ScriptedApprover.rejecting());

    assertThat(report.actions()).singleElement().satisfies(a -> assertThat(a.status()).isEqualTo(ActionStatus.REJECTED));
    assertThat(outbox()).isEmpty();
    assertThat(ReviewHarness.eventTypes(report)).doesNotContain(EventType.ACTION_EXECUTED);
    assertThat(ApprovalAudit.violations(Path.of(report.trajectoryPath()))).isEmpty();
  }

  @Test
  void anApproverErrorWritesNothing() throws Exception {
    var report = review(ScriptedApprover.failing());

    assertThat(report.actions()).singleElement()
        .satisfies(a -> assertThat(a.status()).isEqualTo(ActionStatus.PENDING_APPROVAL));
    assertThat(outbox()).isEmpty();
    assertThat(ReviewHarness.eventTypes(report)).doesNotContain(EventType.ACTION_EXECUTED);
  }

  @Test
  void anExecutorThatNeverFinishesDoesNotHangTheSession() throws Exception {
    var packet = TestPackets.missingIdProof();
    ActionExecutor stuck = (orgId, sessionId, packetId, action) -> {
      try {
        Thread.sleep(3_000);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      throw new java.io.IOException("gave up");
    };
    var report = reviewWith(packet, stuck, TestSettings.create(out, "timeouts.execution = 300ms"));

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.actions()).singleElement().satisfies(a -> assertThat(a.status()).isEqualTo(ActionStatus.APPROVED));
    assertThat(ReviewHarness.trajectory(report)).anySatisfy(e -> {
      assertThat(e.eventType()).isEqualTo(EventType.ERROR);
      assertThat(e.payload()).containsEntry("step", "execution");
      assertThat(e.payload().get("cause").toString()).contains("did not finish");
    });
  }

  private ReviewReport reviewWith(org.enrollcheck.api.model.Packet packet, ActionExecutor executor,
      org.enrollcheck.core.config.EnrollCheckSettings settings) {
    var deps = new SessionDeps(ReviewerScripts.happyPath(packet), ReviewerScripts.happyPath(packet),
        InMemoryKnowledgeStore::new, settings, Clock.systemUTC(), Duration.ofMillis(10),
        (plugin, t) -> JudgeActor.stub(t), executor);
    var supervisor = testKit.spawn(ReviewSupervisor.create(new PluginRegistry(List.of(new FakePlugin())), deps,
        ScriptedApprover.approving()));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    supervisor.tell(new ReviewSupervisor.SubmitPacket(packet, probe.getRef()));
    return ((ReviewSupervisor.ReviewDone) probe.expectMessageClass(ReviewSupervisor.SubmitResult.class,
        Duration.ofSeconds(10))).report();
  }

  @Test
  void executorFailureLeavesTheActionApproved() throws Exception {
    var packet = TestPackets.missingIdProof();
    ActionExecutor broken = (orgId, sessionId, packetId, action) -> {
      throw new java.io.IOException("disk full");
    };
    var settings = TestSettings.create(out);
    var deps = new SessionDeps(ReviewerScripts.happyPath(packet), ReviewerScripts.happyPath(packet),
        InMemoryKnowledgeStore::new, settings, Clock.systemUTC(), Duration.ofMillis(10),
        (plugin, t) -> JudgeActor.stub(t), broken);
    var supervisor = testKit.spawn(ReviewSupervisor.create(new PluginRegistry(List.of(new FakePlugin())), deps,
        ScriptedApprover.approving()));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    supervisor.tell(new ReviewSupervisor.SubmitPacket(packet, probe.getRef()));
    var report = ((ReviewSupervisor.ReviewDone) probe.expectMessageClass(ReviewSupervisor.SubmitResult.class,
        Duration.ofSeconds(10))).report();

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.actions()).singleElement().satisfies(a -> {
      assertThat(a.status()).isEqualTo(ActionStatus.APPROVED);
      assertThat(a.outboxFile()).isNull();
    });
    var events = ReviewHarness.trajectory(report);
    assertThat(events).noneMatch(e -> e.eventType() == EventType.ACTION_EXECUTED);
    assertThat(events).anySatisfy(e -> {
      assertThat(e.eventType()).isEqualTo(EventType.ERROR);
      assertThat(e.payload()).containsEntry("step", "execution");
      assertThat(e.payload().get("cause").toString()).contains("disk full");
    });
  }

  /** FR-19: the person's edited draft is logged with the approval, and it is exactly what runs. */
  @Test
  void anEditedDraftIsLoggedAndIsWhatRuns() throws Exception {
    String edited = "Hello,\n\nPlease send a copy of your ID.\n";
    var report = review(new ScriptedApprover(a -> java.util.concurrent.CompletableFuture.completedFuture(
        org.enrollcheck.core.approval.Decision.approvedWithEdit("dana", edited))));

    assertThat(report.actions()).singleElement().satisfies(a -> {
      assertThat(a.status()).isEqualTo(org.enrollcheck.core.model.ActionStatus.EXECUTED);
      assertThat(a.draft()).isEqualTo(edited);
      assertThat(a.decidedBy()).isEqualTo("dana");
    });
    assertThat(Files.readString(outbox().get(0))).endsWith(edited);
    var decided = ReviewHarness.trajectory(report).stream()
        .filter(e -> e.eventType() == EventType.APPROVAL_DECIDED).findFirst().orElseThrow();
    assertThat(decided.payload()).containsEntry("editedDraft", edited).containsEntry("decidedBy", "dana");
    assertThat(org.enrollcheck.core.report.ApprovalAudit.violations(ReviewHarness.trajectory(report))).isEmpty();
  }

  /** An edit sent with a rejection is dropped: nothing runs, and no edited draft is logged. */
  @Test
  void anEditWithARejectionIsIgnored() throws Exception {
    var report = review(new ScriptedApprover(a -> java.util.concurrent.CompletableFuture.completedFuture(
        new org.enrollcheck.core.approval.Decision(org.enrollcheck.core.approval.Decision.Outcome.REJECTED, "dana",
            "not needed", "edited"))));
    assertThat(outbox()).isEmpty();
    assertThat(report.actions().get(0).draft()).doesNotContain("edited");
    assertThat(ReviewHarness.trajectory(report)).filteredOn(e -> e.eventType() == EventType.APPROVAL_DECIDED)
        .allSatisfy(e -> assertThat(e.payload()).doesNotContainKey("editedDraft"));
  }
}
