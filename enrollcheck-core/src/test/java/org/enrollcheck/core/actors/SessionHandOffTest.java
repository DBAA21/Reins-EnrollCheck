package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Hand-off mode (DR-11, review finding 1): a FULL session stores its approval requests itself before
 * SESSION_COMPLETED and completes with its actions PENDING_APPROVAL; nobody is asked while it runs; a failed store
 * write ends it FAILED; the supervisor wakes the durable ApprovalActor, which then decides and runs the action.
 */
class SessionHandOffTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  private final DurableFixture f = new DurableFixture();
  private final ScriptedApprover approver = ScriptedApprover.approving();

  private ReviewReport review(ActorRef<ApprovalActor.Command> durable) {
    Packet packet = TestPackets.missingIdProof();
    var settings = TestSettings.create(out);
    var llm = ReviewerScripts.happyPath(packet);
    var deps = new SessionDeps(llm, llm, InMemoryKnowledgeStore::new, settings, f.clock, Duration.ofMillis(10),
        (plugin, t) -> JudgeActor.stub(t), f.executor, f.data, (orgId, report) -> "report:" + report.sessionId());
    var supervisor = testKit.spawn(ReviewSupervisor.create(new PluginRegistry(List.of(new FakePlugin())), deps,
        approver, f.deps(), durable));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    supervisor.tell(new ReviewSupervisor.SubmitPacket(f.org, packet, ReviewConfig.FULL, probe.getRef(), null));
    var result = probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, Duration.ofSeconds(10));
    return ((ReviewSupervisor.ReviewDone) result).report();
  }

  private List<TrajectoryEvent> events(ReviewReport report) {
    return f.data.events(f.org, report.sessionId());
  }

  @Test
  void aFullSessionStoresItsRequestsAndCompletesWithoutWaiting() {
    TestProbe<ApprovalActor.Command> durable = testKit.createTestProbe();
    var report = review(durable.getRef());

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    Action action = report.actions().get(0);
    assertThat(report.actions()).singleElement()
        .satisfies(a -> assertThat(a.status()).isEqualTo(ActionStatus.PENDING_APPROVAL));
    assertThat(approver.asked()).isEmpty();
    assertThat(f.executor.calls).hasValue(0);

    PendingApproval row = f.rows.find(f.org, action.actionId()).orElseThrow();
    assertThat(row.state()).isEqualTo(PendingApproval.State.OPEN);
    assertThat(row.sessionId()).isEqualTo(report.sessionId());
    assertThat(row.pluginId()).isEqualTo(new FakePlugin().id());
    assertThat(row.action().draft()).isEqualTo(action.draft());
    assertThat(row.nextDueAt()).isEqualTo(row.createdAt().plus(DurableFixture.TIMING.remindEvery()));

    var types = events(report).stream().map(TrajectoryEvent::eventType).toList();
    assertThat(types).contains(EventType.APPROVAL_REQUESTED).doesNotContain(EventType.APPROVAL_DECIDED,
        EventType.ACTION_EXECUTED);
    assertThat(types.indexOf(EventType.APPROVAL_REQUESTED)).isLessThan(types.indexOf(EventType.SESSION_COMPLETED));

    var open = durable.expectMessageClass(ApprovalActor.Open.class, Duration.ofSeconds(5));
    assertThat(open.orgId()).isEqualTo(f.org);
    assertThat(open.actionIds()).containsExactly(action.actionId());
  }

  @Test
  void aFailedStoreWriteEndsTheSessionFailed() {
    f.store.failInserts.set(1);
    TestProbe<ApprovalActor.Command> durable = testKit.createTestProbe();
    var report = review(durable.getRef());

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).contains("approval requests could not be stored");
    assertThat(report.actions()).allSatisfy(a -> assertThat(a.status()).isNotEqualTo(ActionStatus.PENDING_APPROVAL));
    assertThat(f.rows.unfinished()).isEmpty();
    assertThat(events(report)).anySatisfy(e -> {
      assertThat(e.eventType()).isEqualTo(EventType.ERROR);
      assertThat(e.payload()).containsEntry("step", "approval");
    });
    assertThat(events(report)).noneMatch(e -> e.eventType() == EventType.APPROVAL_REQUESTED);
    durable.expectNoMessage(Duration.ofMillis(300));
    assertThat(approver.asked()).isEmpty();
  }

  /** End to end: hand-off, then a user's approval through the durable actor runs the action once (FR-18). */
  @Test
  void theHandedOffActionRunsOnceAfterItIsApproved() {
    var durable = testKit.spawn(ApprovalActor.durable(f.deps()));
    var report = review(durable);
    Action action = report.actions().get(0);
    PendingApproval row = f.rows.find(f.org, action.actionId()).orElseThrow();
    DurableFixture.eventually(() -> f.listener.count("opened") == 1);

    assertThat(f.decide(testKit, durable, row, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(row).state() == PendingApproval.State.EXECUTED);

    assertThat(f.data.messages(f.org)).singleElement()
        .satisfies(m -> assertThat(m.sessionId()).isEqualTo(report.sessionId()));
    var events = events(report);
    assertThat(events).filteredOn(e -> e.eventType() == EventType.ACTION_EXECUTED).hasSize(1);
    assertThat(events).extracting(TrajectoryEvent::seq).doesNotHaveDuplicates();
    assertThat(ApprovalAudit.violations(events)).isEmpty();
    assertThat(ApprovalAudit.unnamedDecisions(events)).isEmpty();
  }
}
