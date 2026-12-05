package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.notify.Notice;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.Test;

/** FR-17, DR-10: an escalated request tells its own organization's active Org admins, through the Notifier. */
class EscalationNoticesTest {

  private static UserAccount user(OrgId org, String email, Role role, boolean active) {
    return new UserAccount(UUID.randomUUID(), org, email, email, role, "x", active, Instant.now(), null);
  }

  @Test
  void anEscalationNotifiesTheActiveOrgAdminsOfThePacketsOrganizationOnly() throws Exception {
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

    String packet = UUID.randomUUID().toString();
    var action = new Action(UUID.randomUUID().toString(), "reminder_email", "applicant", "Hello, Riley",
        List.of("f1"), ActionStatus.PENDING_APPROVAL, null);
    approver.track(a, packet);
    approver.decide(packet, action);
    approver.escalated(packet, action);

    Instant until = Instant.now().plus(Duration.ofSeconds(5));
    while (sent.isEmpty() && Instant.now().isBefore(until)) {
      Thread.sleep(20);
    }
    assertThat(sent).singleElement().satisfies(n -> {
      assertThat(n.orgId()).isEqualTo(a);
      assertThat(n.to()).containsExactly("admin@a.example");
      assertThat(n.key()).isEqualTo("escalation:" + action.actionId());
      // The notice names no applicant and quotes no draft.
      assertThat(n.body()).doesNotContain("Riley").contains("Approvals");
    });
    notices.destroy();
  }

  @Test
  void aPacketWhoseOrganizationIsUnknownTellsNobody() throws Exception {
    List<Notice> sent = new CopyOnWriteArrayList<>();
    var approver = new WebApprover();
    var notices = new EscalationNotices(approver, new InMemoryUserStore(), sent::add);
    var action = new Action(UUID.randomUUID().toString(), "reminder_email", "applicant", "d", List.of(),
        ActionStatus.PENDING_APPROVAL, null);
    approver.escalated(UUID.randomUUID().toString(), action);
    Thread.sleep(100);
    assertThat(sent).isEmpty();
    notices.destroy();
  }
}
