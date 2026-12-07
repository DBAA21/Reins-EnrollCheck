package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.core.actors.ApprovalActor;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Review finding 1, the three ways the report and the requests can disagree, each settled at start or on the first
 * decision: a report showing a pending action with no stored request; requests stored by a review whose report was
 * never saved; and requests whose wake-up (Open) was lost.
 */
class ApprovalReconcileTest {

  @TempDir Path dir;

  private final InMemoryPacketData data = new InMemoryPacketData();
  private final InMemoryApprovalStore approvals = new InMemoryApprovalStore(data);

  private static Action action() {
    return new Action(UUID.randomUUID().toString(), "reminder_email", "applicant", "Hello Riley",
        List.of("f1"), ActionStatus.PENDING_APPROVAL, null);
  }

  private static StoredPacket packet(String packetId, String sessionId, PacketStatus status) {
    return new StoredPacket(packetId, "library-card", HandOffRig.APPLICANT, LocalDate.of(2026, 12, 5), List.of(),
        Instant.now(), status, sessionId, "audit:" + sessionId, null, Instant.now(), Map.of(), null,
        TestRepos.ORG.toString());
  }

  private static ReviewReport report(String packetId, String sessionId, Action a, Instant finishedAt) {
    return new ReviewReport(sessionId, packetId, "library-card", SessionStatus.COMPLETED, null, "offline",
        finishedAt.minusSeconds(5), finishedAt, List.of(), List.of(a), Map.of(), Usage.NONE, "audit:" + sessionId);
  }

  private ApprovalActor.DecideReply approve(HandOffRig rig, String actionId) throws Exception {
    return rig.reviews.decide(TestRepos.ORG, actionId, Decision.approved("dana").byUser("u-1"), Role.STAFF)
        .toCompletableFuture().get();
  }

  /** A report shows an action pending but no request holds it: one is stored, requested when the report was. */
  @Test
  void aPendingActionWithoutARequestGetsOne() throws Exception {
    String packetId = UUID.randomUUID().toString();
    String sessionId = UUID.randomUUID().toString();
    Action a = action();
    // Requested a minute ago (an older one would escalate at once: its timers catch up from that time).
    Instant finished = Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
    var store0 = TestRepos.repository(HandOffRig.web(dir), data);
    store0.save(packet(packetId, sessionId, PacketStatus.NEEDS_APPROVAL));
    store0.saveReport(TestRepos.ORG, packetId, report(packetId, sessionId, a, finished));

    try (var rig = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      var row = approvals.find(TestRepos.ORG, a.actionId()).orElseThrow();
      assertThat(row.state()).isEqualTo(PendingApproval.State.OPEN);
      assertThat(row.createdAt()).isEqualTo(finished);
      assertThat(row.sessionId()).isEqualTo(sessionId);

      assertThat(approve(rig, a.actionId())).isInstanceOf(ApprovalActor.Accepted.class);
      rig.await(packetId, Set.of(PacketStatus.DONE));
      assertThat(approvals.find(TestRepos.ORG, a.actionId()).orElseThrow().state())
          .isEqualTo(PendingApproval.State.EXECUTED);
      assertThat(data.messages(TestRepos.ORG)).hasSize(1);
    }
  }

  /**
   * Requests were stored, then the server stopped before the report was saved: the packet shows Failed (FR-25) and
   * its requests are withdrawn, with an audit event, so nothing of a failed packet can be approved.
   */
  @Test
  void requestsOfAReviewWhoseReportWasNeverSavedAreWithdrawn() throws Exception {
    String packetId = UUID.randomUUID().toString();
    String sessionId = UUID.randomUUID().toString();
    Action a = action();
    TestRepos.repository(HandOffRig.web(dir), data).save(packet(packetId, sessionId, PacketStatus.REVIEWING));
    approvals.insert(List.of(PendingApproval.open(TestRepos.ORG, sessionId, packetId, "library-card", a,
        Instant.now(), ApprovalTiming.DEFAULT)));

    try (var rig = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      assertThat(rig.store.find(TestRepos.ORG, packetId).orElseThrow().status()).isEqualTo(PacketStatus.FAILED);
      assertThat(approvals.find(TestRepos.ORG, a.actionId()).orElseThrow().state())
          .isEqualTo(PendingApproval.State.WITHDRAWN);
      assertThat(data.events(TestRepos.ORG, sessionId)).filteredOn(e -> e.eventType() == EventType.ERROR)
          .singleElement().satisfies(e -> assertThat(e.payload()).containsEntry("actionId", a.actionId()));
      assertThat(approve(rig, a.actionId()))
          .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.ALREADY_DECIDED));
      assertThat(data.messages(TestRepos.ORG)).isEmpty();
    }
  }

  /** A failed packet's requests that are still open are withdrawn at start, whatever left them open. */
  @Test
  void openRequestsOfAFailedPacketAreWithdrawnAtStart() throws Exception {
    String packetId = UUID.randomUUID().toString();
    String sessionId = UUID.randomUUID().toString();
    Action a = action();
    var store0 = TestRepos.repository(HandOffRig.web(dir), data);
    store0.save(packet(packetId, sessionId, PacketStatus.FAILED));
    approvals.insert(List.of(PendingApproval.open(TestRepos.ORG, sessionId, packetId, "library-card", a,
        Instant.now(), ApprovalTiming.DEFAULT)));

    try (var rig = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      assertThat(approvals.find(TestRepos.ORG, a.actionId()).orElseThrow().state())
          .isEqualTo(PendingApproval.State.WITHDRAWN);
    }
  }

  /** The request and report are stored but the ApprovalActor was never woken: the first decision finds it anyway. */
  @Test
  void aRequestWhoseOpenWasLostCanStillBeApproved() throws Exception {
    try (var rig = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      String packetId = UUID.randomUUID().toString();
      String sessionId = UUID.randomUUID().toString();
      Action a = action();
      rig.store.save(packet(packetId, sessionId, PacketStatus.NEEDS_APPROVAL));
      rig.store.saveReport(TestRepos.ORG, packetId, report(packetId, sessionId, a, Instant.now()));
      approvals.insert(List.of(PendingApproval.open(TestRepos.ORG, sessionId, packetId, "library-card", a,
          Instant.now(), ApprovalTiming.DEFAULT)));

      assertThat(approve(rig, a.actionId())).isInstanceOf(ApprovalActor.Accepted.class);
      rig.await(packetId, Set.of(PacketStatus.DONE));
      assertThat(data.messages(TestRepos.ORG)).hasSize(1);
    }
  }
}
