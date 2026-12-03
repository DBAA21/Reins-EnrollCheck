package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.junit.jupiter.api.Test;

/** FR-17 and UI-09 in the web approver: reminders are counted, and an escalated request can't be approved. */
class WebApproverTest {

  private static Action action() {
    return new Action("a1", "reminder_email", "applicant", "draft", List.of("f1"), ActionStatus.PENDING_APPROVAL,
        null, null);
  }

  @Test
  void remindersAreCountedAndADecisionCompletesTheRequest() {
    var approver = new WebApprover();
    var answer = approver.decide("p-1", action()).toCompletableFuture();
    approver.remind("p-1", action(), 1);
    approver.remind("p-1", action(), 2);
    assertThat(approver.find("p-1~a1")).hasValueSatisfying(w -> assertThat(w.reminders()).isEqualTo(2));

    assertThat(approver.answer("p-1~a1", Decision.approved("dana"))).isEmpty();
    assertThat(answer.join().decidedBy()).isEqualTo("dana");
    assertThat(approver.waiting()).isEmpty();
    assertThat(approver.answer("p-1~a1", Decision.approved("dana"))).contains(WebApprover.Refusal.UNKNOWN);
  }

  /** UI-09: an escalated request stays listed as escalated until its review ends, and can't be approved. */
  @Test
  void anEscalatedRequestCanNoLongerBeApproved() {
    var approver = new WebApprover();
    var answer = approver.decide("p-2", action()).toCompletableFuture();
    approver.escalated("p-2", action());
    assertThat(approver.waiting()).singleElement().satisfies(w -> assertThat(w.escalated()).isTrue());
    assertThat(approver.answer("p-2~a1", Decision.approved("dana"))).contains(WebApprover.Refusal.ESCALATED);
    assertThat(answer).isNotDone();
    approver.forget("p-2");
    assertThat(approver.waiting()).isEmpty();
  }

  /** The session's backstop withdrew the request: it leaves the queue and can't be answered. */
  @Test
  void aCancelledRequestLeavesTheQueue() {
    var approver = new WebApprover();
    approver.decide("p-3", action());
    approver.cancelled("p-3", action());
    assertThat(approver.waiting()).isEmpty();
    assertThat(approver.answer("p-3~a1", Decision.approved("dana"))).contains(WebApprover.Refusal.UNKNOWN);
  }

  @Test
  void theSameActionIdInTwoPacketsIsTwoRequests() {
    var approver = new WebApprover();
    approver.decide("p-a", action());
    approver.decide("p-b", action());
    assertThat(approver.waiting()).extracting(WebApprover.Waiting::key).containsExactlyInAnyOrder("p-a~a1", "p-b~a1");
  }
}
