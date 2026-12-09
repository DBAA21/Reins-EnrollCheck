package org.enrollcheck.core.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.Test;

/** A waiting request revised after a dismissal keeps its state, request time, reminders and due time. */
class PendingApprovalRevisedTest {

  private static final ApprovalTiming TIMING = new ApprovalTiming(Duration.ofSeconds(10), 2, Duration.ofSeconds(10));

  @Test
  void revisedKeepsEverythingButTheAction() {
    Action a = new Action("a-1", "reminder_email", "holder", "- one\n- two", List.of("f1", "f2"),
        ActionStatus.PROPOSED, null);
    PendingApproval row = PendingApproval.open(OrgId.random(), "s-1", "p-1", "fake", a,
        Instant.parse("2026-12-05T10:00:00Z"), TIMING).reminded(TIMING).escalated();

    PendingApproval next = row.revised(row.action().revised(List.of("f2"), "- two"));

    assertThat(next.action().findingIds()).containsExactly("f2");
    assertThat(next.action().draft()).isEqualTo("- two");
    assertThat(next.action().status()).isEqualTo(ActionStatus.ESCALATED);
    assertThat(next.state()).isEqualTo(PendingApproval.State.ESCALATED);
    assertThat(next.createdAt()).isEqualTo(row.createdAt());
    assertThat(next.reminders()).isEqualTo(1);
    assertThat(next.nextDueAt()).isEqualTo(row.nextDueAt());
    assertThat(next.version()).isEqualTo(row.version());
    assertThatThrownBy(() -> row.revised(new Action("other", "reminder_email", "holder", "x", List.of("f2"),
        ActionStatus.PENDING_APPROVAL, null))).isInstanceOf(IllegalArgumentException.class);
  }
}
