package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.typed.javadsl.AskPattern;
import com.typesafe.config.ConfigFactory;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** D8 with hand-off: the durable ApprovalActor runs as the second singleton, "approvals", reached by its proxy. */
class ReviewSystemHandOffTest {

  @TempDir Path out;

  @Test
  void aHandedOffActionIsDecidedThroughTheApprovalsSingleton() throws Exception {
    var f = new DurableFixture();
    var packet = TestPackets.missingIdProof();
    var llm = ReviewerScripts.happyPath(packet);
    var deps = new SessionDeps(llm, llm, InMemoryKnowledgeStore::new, TestSettings.create(out), f.clock,
        Duration.ofMillis(10), (plugin, t) -> JudgeActor.stub(t), f.executor, f.data,
        (orgId, report) -> "report:" + report.sessionId());
    var approver = ScriptedApprover.approving();
    try (var rs = ReviewSystem.start("enrollcheck-handoff-test", ConfigFactory.load(),
        new PluginRegistry(List.of(new FakePlugin())), deps, approver, f.deps())) {
      var approvals = rs.approvals().orElseThrow();

      var result = AskPattern.<ReviewSupervisor.Command, ReviewSupervisor.SubmitResult>ask(rs.supervisor(),
              r -> new ReviewSupervisor.SubmitPacket(f.org, packet, ReviewConfig.FULL, r, null), Duration.ofSeconds(20),
              rs.system().scheduler())
          .toCompletableFuture().get(25, TimeUnit.SECONDS);
      var report = ((ReviewSupervisor.ReviewDone) result).report();
      assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
      assertThat(report.actions().get(0).status()).isEqualTo(ActionStatus.PENDING_APPROVAL);
      DurableFixture.eventually(() -> f.listener.count("opened") == 1);

      PendingApproval row = f.rows.find(f.org, report.actions().get(0).actionId()).orElseThrow();
      var reply = AskPattern.<ApprovalActor.Command, ApprovalActor.DecideReply>ask(approvals,
              r -> new ApprovalActor.Decide(f.org, row.actionId(), Decision.approved("dana").byUser("u-1"), Role.STAFF,
                  f.clock.peek().plusSeconds(10), r), Duration.ofSeconds(10), rs.system().scheduler())
          .toCompletableFuture().get(15, TimeUnit.SECONDS);
      assertThat(reply).isInstanceOf(ApprovalActor.Accepted.class);
      DurableFixture.eventually(() -> f.row(row).state() == PendingApproval.State.EXECUTED);
      assertThat(f.data.messages(f.org)).hasSize(1);
      assertThat(approver.asked()).isEmpty();
    }
  }

  @Test
  void waitModeStartsNoApprovalsSingleton() throws Exception {
    var packet = TestPackets.missingIdProof();
    var deps = new SessionDeps(ReviewerScripts.happyPath(packet), InMemoryKnowledgeStore::new,
        TestSettings.create(out), java.time.Clock.systemUTC(), Duration.ofMillis(10), JudgeActor::stub);
    try (var rs = ReviewSystem.start("enrollcheck-wait-test", ConfigFactory.load(),
        new PluginRegistry(List.of(new FakePlugin())), deps, ScriptedApprover.rejecting())) {
      assertThat(rs.approvals()).isEmpty();
    }
  }
}
