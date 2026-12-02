package org.enrollcheck.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.junit.jupiter.api.Test;

/** NFR-01: an execution needs an earlier APPROVED decision for the same action. */
class ApprovalAuditTest {

  private final List<TrajectoryEvent> events = new ArrayList<>();

  private void add(EventType type, Map<String, Object> payload) {
    events.add(new TrajectoryEvent("s", events.size() + 1, Instant.EPOCH, "x", type, payload, null, null, null));
  }

  private void decided(String actionId, String outcome) {
    add(EventType.APPROVAL_DECIDED, Map.of("actionId", actionId, "outcome", outcome));
  }

  private void executed(String actionId) {
    add(EventType.ACTION_EXECUTED, Map.of("actionId", actionId));
  }

  @Test
  void approvedThenExecutedIsClean() {
    add(EventType.APPROVAL_REQUESTED, Map.of("actionId", "a1"));
    decided("a1", "APPROVED");
    executed("a1");
    decided("a2", "REJECTED");
    assertThat(ApprovalAudit.violations(events)).isEmpty();
  }

  @Test
  void executionWithoutAnyApprovalIsAViolation() {
    add(EventType.APPROVAL_REQUESTED, Map.of("actionId", "a1"));
    executed("a1");
    assertThat(ApprovalAudit.violations(events)).singleElement().asString()
        .contains("seq 2").contains("without an earlier APPROVED decision");
  }

  @Test
  void anotherActionsApprovalOrARejectionDoesNotCount() {
    decided("a2", "APPROVED");
    decided("a1", "REJECTED");
    add(EventType.ESCALATED, Map.of("actionId", "a1"));
    executed("a1");
    assertThat(ApprovalAudit.violations(events)).hasSize(1);
  }

  @Test
  void approvalAfterTheExecutionIsTooLate() {
    executed("a1");
    decided("a1", "APPROVED");
    assertThat(ApprovalAudit.violations(events)).hasSize(1);
  }

  @Test
  void oneApprovalAllowsOneExecution() {
    decided("a1", "APPROVED");
    executed("a1");
    executed("a1");
    assertThat(ApprovalAudit.violations(events)).singleElement().asString().contains("more than once");
  }
}
