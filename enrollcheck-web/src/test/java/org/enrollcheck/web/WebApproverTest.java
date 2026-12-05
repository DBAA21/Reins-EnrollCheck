package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.junit.jupiter.api.Test;

/** FR-17 and UI-09 in the web approver: reminders are counted, and an escalated request can't be approved. */
class WebApproverTest {

  /** DR-02: action ids are UUIDs, unique across packets; this fixed one stands for "the action". */
  static final String A1 = "6f1c1d1e-0000-4000-8000-0000000000a1";

  private static Action action() {
    return action(A1);
  }

  private static Action action(String id) {
    return new Action(id, "reminder_email", "applicant", "draft", List.of("f1"), ActionStatus.PENDING_APPROVAL,
        null, null);
  }

  @Test
  void remindersAreCountedAndADecisionCompletesTheRequest() {
    var approver = new WebApprover();
    var answer = approver.decide("p-1", action()).toCompletableFuture();
    approver.remind("p-1", action(), 1);
    approver.remind("p-1", action(), 2);
    assertThat(approver.find(A1)).hasValueSatisfying(w -> assertThat(w.reminders()).isEqualTo(2));

    assertThat(approver.answer(A1, Decision.approved("dana"))).isEmpty();
    assertThat(answer.join().decidedBy()).isEqualTo("dana");
    assertThat(approver.waiting()).isEmpty();
    assertThat(approver.answer(A1, Decision.approved("dana"))).contains(WebApprover.Refusal.UNKNOWN);
  }

  /** UI-09: an escalated request stays listed as escalated until its review ends, and can't be approved. */
  @Test
  void anEscalatedRequestCanNoLongerBeApproved() {
    var approver = new WebApprover();
    var answer = approver.decide("p-2", action()).toCompletableFuture();
    approver.escalated("p-2", action());
    assertThat(approver.waiting()).singleElement().satisfies(w -> assertThat(w.escalated()).isTrue());
    assertThat(approver.answer(A1, Decision.approved("dana"))).contains(WebApprover.Refusal.ESCALATED);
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
    assertThat(approver.answer(A1, Decision.approved("dana"))).contains(WebApprover.Refusal.UNKNOWN);
  }

  /**
   * Two packets' requests are two requests, each answered on its own. (Before DR-02 action ids repeated across
   * packets, so the key had to include the packet; now each action's UUID is its key.)
   */
  @Test
  void twoPacketsRequestsAreSeparate() {
    var approver = new WebApprover();
    String other = "6f1c1d1e-0000-4000-8000-0000000000b2";
    var first = approver.decide("p-a", action()).toCompletableFuture();
    var second = approver.decide("p-b", action(other)).toCompletableFuture();
    assertThat(approver.waiting()).extracting(WebApprover.Waiting::key).containsExactlyInAnyOrder(A1, other);
    assertThat(approver.answer(other, Decision.approved("dana"))).isEmpty();
    assertThat(second.join().decidedBy()).isEqualTo("dana");
    assertThat(first).isNotDone();
  }
}
