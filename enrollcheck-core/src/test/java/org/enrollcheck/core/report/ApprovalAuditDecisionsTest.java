package org.enrollcheck.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.junit.jupiter.api.Test;

/** M3 "every approval names its user" and one decision per action (review findings 2 and 15). */
class ApprovalAuditDecisionsTest {

  private final List<TrajectoryEvent> events = new ArrayList<>();

  private void decided(String actionId, String outcome, String by, String byId) {
    Map<String, Object> p = new HashMap<>(Map.of("actionId", actionId, "outcome", outcome, "decidedBy", by));
    if (byId != null) {
      p.put("decidedById", byId);
    }
    events.add(new TrajectoryEvent("s", events.size() + 1, Instant.EPOCH, "approval", EventType.APPROVAL_DECIDED, p,
        null, null, null));
  }

  @Test
  void aSecondDecisionOnTheSameActionIsAViolation() {
    decided("a1", "REJECTED", "dana", "u-1");
    decided("a1", "APPROVED", "sam", "u-2");
    assertThat(ApprovalAudit.violations(events)).singleElement().asString()
        .contains("seq 2").contains("more than one APPROVAL_DECIDED");
  }

  @Test
  void aPersonsDecisionWithoutAUserIdIsUnnamed() {
    decided("a1", "APPROVED", "dana", null);
    decided("a2", "REJECTED", "sam", "u-2");
    assertThat(ApprovalAudit.unnamedDecisions(events)).singleElement().asString().contains("a1");
  }

  @Test
  void policyAndTimerDecisionsNameNoUserAndAreFine() {
    decided("a1", "REJECTED", "policy:unlisted-action-type", null);
    decided("a2", "NO_DECISION", "error", null);
    decided("a3", "ESCALATED", "timer:escalation", null);
    assertThat(ApprovalAudit.unnamedDecisions(events)).isEmpty();
  }

  @Test
  void theUserMustBelongToTheOrganization() {
    decided("a1", "APPROVED", "dana", "u-1");
    decided("a2", "APPROVED", "eve", "u-9");
    assertThat(ApprovalAudit.unnamedDecisions(events, "u-1"::equals)).singleElement().asString()
        .contains("a2").contains("u-9");
  }
}
