package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Set;
import org.enrollcheck.core.actors.ApprovalActor;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DR-11 in the web app: a document request waiting when the server restarts is still there afterwards, still
 * decidable, and runs once when approved; the packet becomes Done only then (review finding 8).
 */
class ApprovalRestartTest {

  @TempDir Path dir;

  @Test
  void aPendingRequestSurvivesARestartAndRunsOnceWhenApproved() throws Exception {
    var data = new InMemoryPacketData();
    var approvals = new InMemoryApprovalStore(data);
    String packetId;
    PendingApproval before;
    try (var first = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      packetId = first.upload();
      var waiting = first.await(packetId, Set.of(PacketStatus.NEEDS_APPROVAL));
      assertThat(first.store.report(TestRepos.ORG, packetId)).as("requests show once the report is saved").isPresent();
      before = approvals.forPacket(TestRepos.ORG, packetId).get(0);
      assertThat(before.state()).isEqualTo(PendingApproval.State.OPEN);
      assertThat(before.sessionId()).isEqualTo(waiting.sessionId());
    }

    try (var second = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      // The restart left the packet waiting (it has its report; FR-25 only fails reviews without one).
      assertThat(second.store.find(TestRepos.ORG, packetId).orElseThrow().status())
          .isEqualTo(PacketStatus.NEEDS_APPROVAL);
      var reply = second.reviews.decide(TestRepos.ORG, before.actionId(), Decision.approved("dana").byUser("u-1"),
          Role.STAFF).toCompletableFuture().get();
      assertThat(reply).isInstanceOf(ApprovalActor.Accepted.class);
      var done = second.await(packetId, Set.of(PacketStatus.DONE));

      var row = approvals.find(TestRepos.ORG, before.actionId()).orElseThrow();
      assertThat(row.state()).isEqualTo(PendingApproval.State.EXECUTED);
      assertThat(row.createdAt()).isEqualTo(before.createdAt());
      assertThat(data.messages(TestRepos.ORG)).singleElement()
          .satisfies(m -> assertThat(m.actionId()).isEqualTo(before.actionId()));
      var events = data.events(TestRepos.ORG, done.sessionId());
      assertThat(events).filteredOn(e -> e.eventType() == EventType.ACTION_EXECUTED).hasSize(1);
      assertThat(ApprovalAudit.violations(events)).isEmpty();
    }
  }

  /** Review finding 8: an APPROVED request that hasn't run yet keeps the packet in Needs approval. */
  @Test
  void anApprovedRequestNotYetRunIsNotDone() {
    var report = new org.enrollcheck.core.model.ReviewReport("s", "p", "library-card",
        org.enrollcheck.core.model.SessionStatus.COMPLETED, null, "m", java.time.Instant.now(), java.time.Instant.now(),
        java.util.List.of(), java.util.List.of(), java.util.Map.of(), org.enrollcheck.core.model.Usage.NONE, "audit:s");
    var action = new org.enrollcheck.core.model.Action(java.util.UUID.randomUUID().toString(), "reminder_email",
        "applicant", "d", java.util.List.of(), org.enrollcheck.core.model.ActionStatus.PROPOSED, null);
    var open = PendingApproval.open(TestRepos.ORG, "s", "p", "library-card", action, java.time.Instant.now(),
        org.enrollcheck.core.approval.ApprovalTiming.DEFAULT);
    var approved = open.decided(Decision.approved("dana"), java.time.Instant.now());
    assertThat(PacketService.status(report, java.util.List.of(approved))).isEqualTo(PacketStatus.NEEDS_APPROVAL);
    assertThat(PacketService.status(report, java.util.List.of(approved.executed("outbox:x"))))
        .isEqualTo(PacketStatus.DONE);
    assertThat(PacketService.status(report, java.util.List.of(open.escalated()))).isEqualTo(PacketStatus.NEEDS_APPROVAL);
    assertThat(PacketService.status(report, java.util.List.of(approved.failed("x")))).isEqualTo(PacketStatus.DONE);
  }
}
