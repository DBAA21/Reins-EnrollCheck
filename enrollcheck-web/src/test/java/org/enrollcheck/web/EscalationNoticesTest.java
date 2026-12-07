package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.notify.Notice;
import org.enrollcheck.core.notify.OutboxNotifier;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.Test;

/**
 * FR-17, DR-10: an escalated request tells its own organization's active Org admins, through the Notifier. The
 * organization comes from the stored request; a notice reported again after a restart is kept once (review
 * finding 10); the copy says an Org admin can still approve or reject it (owner decision Q2).
 */
class EscalationNoticesTest {

  private static UserAccount user(OrgId org, String email, Role role, boolean active) {
    return new UserAccount(UUID.randomUUID(), org, email, email, role, "x", active, Instant.now(), null);
  }

  private static PendingApproval escalated(OrgId org) {
    var action = new Action(UUID.randomUUID().toString(), "reminder_email", "applicant", "Hello, Riley",
        List.of("f1"), ActionStatus.PROPOSED, null);
    return PendingApproval.open(org, UUID.randomUUID().toString(), UUID.randomUUID().toString(), "library-card", action,
        Instant.now(), ApprovalTiming.DEFAULT).escalated();
  }

  private static void await(java.util.function.BooleanSupplier done) throws InterruptedException {
    Instant until = Instant.now().plus(Duration.ofSeconds(5));
    while (!done.getAsBoolean() && Instant.now().isBefore(until)) {
      Thread.sleep(20);
    }
  }

  @Test
  void anEscalationNotifiesTheActiveOrgAdminsOfTheRequestsOrganizationOnly() throws Exception {
    OrgId a = OrgId.random();
    OrgId b = OrgId.random();
    var users = new InMemoryUserStore();
    users.create(user(a, "admin@a.example", Role.ORG_ADMIN, true));
    users.create(user(a, "gone@a.example", Role.ORG_ADMIN, false));
    users.create(user(a, "staff@a.example", Role.STAFF, true));
    users.create(user(b, "admin@b.example", Role.ORG_ADMIN, true));
    List<Notice> sent = new CopyOnWriteArrayList<>();
    var approver = new WebApprover();
    var notices = new EscalationNotices(approver, users, sent::add);

    var row = escalated(a);
    approver.escalated(row);

    await(() -> !sent.isEmpty());
    assertThat(sent).singleElement().satisfies(n -> {
      assertThat(n.orgId()).isEqualTo(a);
      assertThat(n.to()).containsExactly("admin@a.example");
      assertThat(n.key()).isEqualTo("escalation:" + row.actionId());
      assertThat(n.packetId()).isEqualTo(row.packetId());
      // The notice names no applicant and quotes no draft, and says an Org admin may still decide.
      assertThat(n.body()).doesNotContain("Riley").contains("Approvals").contains("approve or reject")
          .doesNotContain("will not be sent");
    });
    notices.destroy();
  }

  /** Review finding 10: after a restart the actor reports the escalation again; the outbox keeps one notice. */
  @Test
  void anEscalationReportedAgainAfterARestartLeavesOneNotice() throws Exception {
    OrgId a = OrgId.random();
    var users = new InMemoryUserStore();
    users.create(user(a, "admin@a.example", Role.ORG_ADMIN, true));
    var outbox = new InMemoryPacketData();
    var row = escalated(a);

    var first = new WebApprover();
    var notices1 = new EscalationNotices(first, users, new OutboxNotifier(outbox, Clock.systemUTC()));
    first.escalated(row);
    await(() -> !outbox.messages(a).isEmpty());
    notices1.destroy();

    // The next start: the reload reports it before EscalationNotices is created; it is held, then sent once.
    var second = new WebApprover();
    second.escalated(row);
    var notices2 = new EscalationNotices(second, users, new OutboxNotifier(outbox, Clock.systemUTC()));
    Thread.sleep(200);
    notices2.destroy();
    assertThat(outbox.messages(a)).singleElement()
        .satisfies(m -> assertThat(m.actionId()).isEqualTo("escalation:" + row.actionId()));
  }

  @Test
  void anOrganizationWithoutActiveOrgAdminsTellsNobody() throws Exception {
    List<Notice> sent = new CopyOnWriteArrayList<>();
    var approver = new WebApprover();
    var notices = new EscalationNotices(approver, new InMemoryUserStore(), sent::add);
    approver.escalated(escalated(OrgId.random()));
    Thread.sleep(100);
    assertThat(sent).isEmpty();
    notices.destroy();
  }
}
