package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.Done;
import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.typed.DispatcherSelector;
import akka.pattern.StatusReply;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.enrollcheck.core.action.ActionExecutor;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.AuditSink;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.ReportSink;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * FR-21, FR-22, NFR-01: when the audit log can't be written, the session never reports success, the written report
 * says FAILED too, and an approved action never runs without its APPROVED decision in the audit log.
 */
class SessionAuditFailureTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir java.nio.file.Path out;

  /** Keeps the events it accepts; refuses the ones {@code refuse} matches, as a database that went away would. */
  private static final class BrokenSink implements AuditSink {
    final List<TrajectoryEvent> written = new CopyOnWriteArrayList<>();
    final Predicate<TrajectoryEvent> refuse;

    BrokenSink(Predicate<TrajectoryEvent> refuse) {
      this.refuse = refuse;
    }

    @Override
    public void append(OrgId orgId, TrajectoryEvent event) {
      if (refuse.test(event)) {
        throw new org.enrollcheck.core.store.StoreUnavailableException("database down", null);
      }
      written.add(event);
    }

    @Override
    public String location(OrgId orgId, String sessionId) {
      return "audit:" + sessionId;
    }

    @Override
    public List<TrajectoryEvent> events(OrgId orgId, String sessionId) {
      return List.copyOf(written);
    }
  }

  private final AtomicInteger executed = new AtomicInteger();
  private final List<ReviewReport> reports = new CopyOnWriteArrayList<>();

  private ReviewReport review(AuditSink audit) {
    var packet = TestPackets.missingIdProof();
    ActionExecutor counting = (orgId, sessionId, packetId, action) -> {
      executed.incrementAndGet();
      return "outbox:" + action.actionId();
    };
    ReportSink keep = (orgId, report) -> {
      reports.add(report);
      return "report:" + report.sessionId();
    };
    var deps = new SessionDeps(ReviewerScripts.happyPath(packet), ReviewerScripts.happyPath(packet),
        InMemoryKnowledgeStore::new, TestSettings.create(out), Clock.systemUTC(), Duration.ofMillis(10),
        (plugin, t) -> JudgeActor.stub(t), counting, audit, keep);
    var supervisor = testKit.spawn(ReviewSupervisor.create(new PluginRegistry(List.of(new FakePlugin())), deps,
        ScriptedApprover.approving()));
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    supervisor.tell(new ReviewSupervisor.SubmitPacket(packet, probe.getRef()));
    return ((ReviewSupervisor.ReviewDone) probe.expectMessageClass(ReviewSupervisor.SubmitResult.class,
        Duration.ofSeconds(10))).report();
  }

  @Test
  void anApprovedActionDoesNotRunWhenItsApprovalIsNotInTheAuditLog() {
    var sink = new BrokenSink(e -> e.eventType() == EventType.APPROVAL_DECIDED);
    var report = review(sink);

    assertThat(executed).as("nothing reaches the outbox").hasValue(0);
    assertThat(report.actions()).singleElement().satisfies(a -> {
      assertThat(a.status()).isEqualTo(ActionStatus.APPROVED);
      assertThat(a.outboxFile()).isNull();
    });
    assertThat(sink.written).noneMatch(e -> e.eventType() == EventType.ACTION_EXECUTED);
    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("audit:");
  }

  @Test
  void aSessionWhoseAuditLogFailsReportsFailedAndTheWrittenReportSaysSo() {
    // Everything after the session started is refused.
    var sink = new BrokenSink(e -> e.eventType() != EventType.SESSION_STARTED);
    var report = review(sink);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("audit:");
    assertThat(executed).hasValue(0);
    // FR-22: the last report written (report.json in the CLI) is the FAILED one, not the first COMPLETED one.
    assertThat(reports).isNotEmpty();
    assertThat(reports.get(reports.size() - 1).status()).isEqualTo(SessionStatus.FAILED);
    assertThat(reports.get(reports.size() - 1).error()).startsWith("audit:");
  }

  @Test
  void aWorkingAuditLogStillRunsTheApprovedAction() {
    var sink = new BrokenSink(e -> false);
    var report = review(sink);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(executed).hasValue(1);
    assertThat(reports).singleElement().satisfies(r -> assertThat(r.status()).isEqualTo(SessionStatus.COMPLETED));
    long approvedAt = sink.written.stream().filter(e -> e.eventType() == EventType.APPROVAL_DECIDED)
        .findFirst().orElseThrow().seq();
    long executedAt = sink.written.stream().filter(e -> e.eventType() == EventType.ACTION_EXECUTED)
        .findFirst().orElseThrow().seq();
    assertThat(approvedAt).isLessThan(executedAt);
  }

  @Test
  void theLoggerAnswersFlushWithAnErrorAfterAFailedWrite() {
    var sink = new BrokenSink(e -> e.eventType() == EventType.LLM_REQUEST);
    var logger = testKit.spawn(TrajectoryLogger.create(OrgId.DEVELOPER, "s-1", sink, Clock.systemUTC(), null),
        DispatcherSelector.fromConfig(EnrollCheckSettings.BLOCKING_DISPATCHER));
    var probe = testKit.<StatusReply<Done>>createTestProbe();

    logger.tell(TrajectoryLogger.Log.of("session", EventType.SESSION_STARTED, Map.of()));
    logger.tell(new TrajectoryLogger.Flush(probe.getRef()));
    assertThat(probe.receiveMessage().isSuccess()).isTrue();

    logger.tell(TrajectoryLogger.Log.of("reviewer", EventType.LLM_REQUEST, Map.of()));
    logger.tell(TrajectoryLogger.Log.of("session", EventType.SESSION_COMPLETED, Map.of()));
    logger.tell(new TrajectoryLogger.Flush(probe.getRef()));
    var reply = probe.receiveMessage();
    assertThat(reply.isError()).as("a later successful write does not clear the failure").isTrue();
    assertThat(reply.getError().getMessage()).contains("audit log could not be written");
  }
}
