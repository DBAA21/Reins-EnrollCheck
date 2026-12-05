package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.approval.ApprovalStore;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * UI-09 across a restart (review finding 7): a waiting request's age, reminder count and escalation time come from its
 * stored row, so after a restart its age is still measured from when it was first requested.
 */
class ApprovalTimerApiTest {

  @TempDir Path dir;

  @Test
  void ageRemindersAndEscalationTimeSurviveARestart() throws Exception {
    var data = new InMemoryPacketData();
    var approvals = new InMemoryApprovalStore(data);
    String packetId;
    Instant requestedAt;
    try (var first = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      packetId = first.upload();
      first.await(packetId, Set.of(PacketStatus.NEEDS_APPROVAL));
      var row = approvals.forPacket(TestRepos.ORG, packetId).get(0);
      requestedAt = row.createdAt();
      // One reminder went out before the restart (as the ApprovalActor's timer stores it).
      var timing = first.reviews.settings().approvalTiming();
      approvals.transition(row, row.reminded(timing), new ApprovalStore.AuditEntry("approval", EventType.REMINDER,
          Map.of("actionId", row.actionId(), "reminder", 1, "of", timing.maxReminders()), Instant.now())).orElseThrow();
    }
    Thread.sleep(50);
    Instant restartedAt = Instant.now();

    try (var second = new HandOffRig(HandOffRig.web(dir), data, approvals)) {
      var s = second.store.find(TestRepos.ORG, packetId).orElseThrow();
      var plugin = PluginRegistry.fromClasspath().find("library-card").orElseThrow();
      var timing = second.reviews.settings().approvalTiming();
      var row = approvals.forPacket(TestRepos.ORG, packetId).get(0);
      assertThat(second.controller.actions(TestRepos.ORG, s, plugin)).singleElement().satisfies(v -> {
        assertThat(v.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(v.createdAt()).isEqualTo(requestedAt).isBefore(restartedAt);
        assertThat(v.approvalReminders()).isEqualTo(1);
        assertThat(v.maxApprovalReminders()).isEqualTo(timing.maxReminders());
        assertThat(v.escalatesAt()).isEqualTo(row.escalatesAt(timing))
            .isEqualTo(requestedAt.plus(timing.escalatesAfter()));
      });
    }
  }
}
