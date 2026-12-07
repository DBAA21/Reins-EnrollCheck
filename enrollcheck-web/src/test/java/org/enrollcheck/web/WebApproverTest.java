package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.Test;

/**
 * Hand-off mode (DR-11): the web approver keeps no requests; it is the ApprovalActor's listener and passes each
 * stored change on, with the organization taken from the stored request. (Reminder counts, escalation and decisions
 * are the durable actor's now: DurableApprovalTimersTest, DurableApprovalTest, ApprovalApiTest, ApprovalTimerApiTest.)
 */
class WebApproverTest {

  private static PendingApproval row(OrgId org) {
    var a = new Action(UUID.randomUUID().toString(), "reminder_email", "applicant", "draft", List.of("f1"),
        ActionStatus.PROPOSED, null);
    return PendingApproval.open(org, UUID.randomUUID().toString(), UUID.randomUUID().toString(), "library-card", a,
        Instant.parse("2026-12-05T10:00:00Z"), ApprovalTiming.DEFAULT);
  }

  @Test
  void everyStoredChangeIsPassedOnInOrder() {
    var approver = new WebApprover();
    List<String> seen = new ArrayList<>();
    approver.onChange(r -> seen.add(r.state() + " " + r.reminders()));
    var r = row(OrgId.random());
    approver.opened(r);
    approver.reminded(r.reminded(ApprovalTiming.DEFAULT));
    approver.decided(r.decided(Decision.approved("dana"), Instant.now()));
    assertThat(seen).containsExactly("OPEN 0", "OPEN 1", "APPROVED 0");
  }

  /** The actor may report while the app starts (its reload): nothing is lost before the listeners are there. */
  @Test
  void changesAndEscalationsBeforeTheListenersAreHeldThenPassedOn() {
    var approver = new WebApprover();
    var r = row(OrgId.random());
    approver.escalated(r.escalated());
    List<String> changes = new ArrayList<>();
    List<OrgId> escalations = new ArrayList<>();
    approver.onChange(x -> changes.add(x.actionId() + " " + x.state()));
    approver.onEscalation((org, packet, action) -> escalations.add(org));
    assertThat(changes).containsExactly(r.actionId() + " ESCALATED");
    assertThat(escalations).containsExactly(r.orgId());
  }

  /** The escalation names the request's own organization and packet (no in-memory map of organizations). */
  @Test
  void anEscalationCarriesTheRequestsOrganizationAndPacket() {
    var approver = new WebApprover();
    List<String> told = new ArrayList<>();
    approver.onEscalation((org, packet, action) -> told.add(org + " " + packet + " " + action.actionId()));
    var a = row(OrgId.random());
    var b = row(OrgId.random());
    approver.escalated(a.escalated());
    approver.escalated(b.escalated());
    assertThat(told).containsExactly(a.orgId() + " " + a.packetId() + " " + a.actionId(),
        b.orgId() + " " + b.packetId() + " " + b.actionId());
  }
}
