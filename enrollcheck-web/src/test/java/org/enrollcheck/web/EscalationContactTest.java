package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.notify.Notice;
import org.enrollcheck.core.notify.OutboxNotifier;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.Test;

/**
 * FR-17 with the Settings screen's escalation contact and DR-17's zone (line S, owner decision 5): the contact gets the
 * notice together with the active Org admins, once, de-duplicated without case; a contact who isn't an Org admin reads
 * that only an Org admin can decide; the notice says when the request escalated, in the organization's zone, taken
 * from the stored request and never from a clock when the notice is written; and the address never reaches the log.
 */
class EscalationContactTest {

  /** Escalated at 2026-03-08T07:00Z: 3 AM EDT in New York, 11 PM PST the evening before in Los Angeles. */
  private static final Instant DUE = Instant.parse("2026-03-08T07:00:00Z");

  private final InMemoryUserStore users = new InMemoryUserStore();
  private final InMemoryOrganizationStore orgs =
      new InMemoryOrganizationStore(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), users);
  private final OrgTime time = new OrgTime(orgs, new TimeSettings("UTC"));

  private OrgId org(String name, String zone, String contactName, String contactEmail) {
    OrgId id = orgs.create(name, zone).orgId();
    orgs.saveSettings(id, name, new OrganizationSettings(null, contactName, contactEmail, zone, null, null));
    return id;
  }

  private void user(OrgId org, String email, Role role, boolean active) {
    users.create(new UserAccount(UUID.randomUUID(), org, email, email, role, "x", active, Instant.now(), null));
  }

  /** A request opened so that its escalation was due at {@link #DUE}, then escalated. */
  private static PendingApproval escalated(OrgId org) {
    var timing = new ApprovalTiming(Duration.ofMinutes(5), 0, Duration.ofMinutes(5));
    var action = new Action(UUID.randomUUID().toString(), "reminder_email", "applicant", "Hello, Riley",
        List.of("f1"), ActionStatus.PROPOSED, null);
    return PendingApproval.open(org, UUID.randomUUID().toString(), UUID.randomUUID().toString(), "library-card", action,
        DUE.minus(Duration.ofMinutes(5)), timing).escalated();
  }

  private static void await(java.util.function.BooleanSupplier done) throws InterruptedException {
    Instant until = Instant.now().plus(Duration.ofSeconds(5));
    while (!done.getAsBoolean() && Instant.now().isBefore(until)) {
      Thread.sleep(20);
    }
  }

  private Notice notice(OrgId org, PendingApproval row) throws Exception {
    List<Notice> sent = new CopyOnWriteArrayList<>();
    var approver = new WebApprover();
    var notices = new EscalationNotices(approver, users, sent::add, orgs, time);
    approver.escalated(row);
    await(() -> !sent.isEmpty());
    notices.destroy();
    assertThat(sent).hasSize(1);
    return sent.get(0);
  }

  @Test
  void theContactGetsTheNoticeWithTheActiveOrgAdminsOnce() throws Exception {
    OrgId a = org("A", "America/New_York", "Jordan Lee", "jordan@outside.example");
    user(a, "admin@a.example", Role.ORG_ADMIN, true);
    user(a, "gone@a.example", Role.ORG_ADMIN, false);
    user(a, "staff@a.example", Role.STAFF, true);
    var n = notice(a, escalated(a));
    assertThat(n.to()).containsExactly("admin@a.example", "jordan@outside.example");
    assertThat(n.body()).contains("You get this notice as the organization's escalation contact")
        .contains("Only an Org admin can approve or reject");
  }

  @Test
  void aContactWhoIsAnOrgAdminIsNotAddedTwiceAndReadsTheUsualCopy() throws Exception {
    OrgId a = org("A", "America/New_York", "Admin", "ADMIN@a.example");
    user(a, "admin@a.example", Role.ORG_ADMIN, true);
    var n = notice(a, escalated(a));
    assertThat(n.to()).containsExactly("admin@a.example");
    assertThat(n.body()).doesNotContain("escalation contact");
  }

  @Test
  void withoutAContactOnlyTheActiveOrgAdminsAreTold() throws Exception {
    OrgId a = org("A", "America/New_York", null, null);
    user(a, "admin@a.example", Role.ORG_ADMIN, true);
    assertThat(notice(a, escalated(a)).to()).containsExactly("admin@a.example");
  }

  @Test
  void aContactAloneIsToldWhenNoOrgAdminIsActive() throws Exception {
    OrgId a = org("A", "UTC", "Jordan", "jordan@outside.example");
    user(a, "gone@a.example", Role.ORG_ADMIN, false);
    assertThat(notice(a, escalated(a)).to()).containsExactly("jordan@outside.example");
  }

  /** DR-17: the same escalation reads as each organization's own local time. */
  @Test
  void theEscalationTimeIsInTheOrganizationsZone() throws Exception {
    OrgId ny = org("NY", "America/New_York", null, null);
    OrgId la = org("LA", "America/Los_Angeles", null, null);
    user(ny, "admin@ny.example", Role.ORG_ADMIN, true);
    user(la, "admin@la.example", Role.ORG_ADMIN, true);
    assertThat(notice(ny, escalated(ny)).body()).contains("Escalated on Mar 8, 2026, 3:00:00 AM EDT.");
    assertThat(notice(la, escalated(la)).body()).contains("Escalated on Mar 7, 2026, 11:00:00 PM PST.");
  }

  /**
   * Review finding 2: the time is the event's, from the stored request. A notice written much later (the worker was
   * busy, or the request was reported again after a restart) still names the escalation time, not the write time.
   */
  @Test
  void theTimeComesFromTheRequestNotFromWhenTheNoticeIsWritten() throws Exception {
    OrgId a = org("A", "America/New_York", null, null);
    user(a, "admin@a.example", Role.ORG_ADMIN, true);
    var row = escalated(a);
    var outbox = new InMemoryPacketData();
    // The outbox stamps its own write time two days later; the notice body must not follow it.
    var later = Clock.fixed(DUE.plus(Duration.ofDays(2)), ZoneOffset.UTC);

    var first = new WebApprover();
    var notices1 = new EscalationNotices(first, users, new OutboxNotifier(outbox, later), orgs, time);
    first.escalated(row);
    await(() -> !outbox.messages(a).isEmpty());
    notices1.destroy();
    // The next start reports it again (held until the notices are wired): still one notice, with the same time.
    var second = new WebApprover();
    second.escalated(row);
    var notices2 = new EscalationNotices(second, users, new OutboxNotifier(outbox, later), orgs, time);
    Thread.sleep(200);
    notices2.destroy();

    assertThat(outbox.messages(a)).singleElement()
        .satisfies(m -> assertThat(m.body()).contains("Escalated on Mar 8, 2026, 3:00:00 AM EDT."));
  }

  /** A failed settings read writes no notice and logs no address; the next start reports the request again. */
  @Test
  void aSettingsReadFailureIsLoggedWithoutTheAddress() throws Exception {
    OrgId a = org("A", "UTC", "Jordan", "jordan@outside.example");
    user(a, "admin@a.example", Role.ORG_ADMIN, true);
    var failing = new FailingSettings(orgs);
    List<Notice> sent = new CopyOnWriteArrayList<>();
    var approver = new WebApprover();
    AtomicReference<String> logged = new AtomicReference<>("");
    var appender = new ch.qos.logback.core.AppenderBase<ch.qos.logback.classic.spi.ILoggingEvent>() {
      @Override
      protected void append(ch.qos.logback.classic.spi.ILoggingEvent e) {
        logged.updateAndGet(s -> s + e.getFormattedMessage() + "\n");
      }
    };
    var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(EscalationNotices.class);
    appender.start();
    logger.addAppender(appender);
    try {
      var notices = new EscalationNotices(approver, users, sent::add, failing, new OrgTime(failing,
          new TimeSettings("UTC")));
      approver.escalated(escalated(a));
      await(() -> !logged.get().isEmpty());
      notices.destroy();
    } finally {
      logger.detachAppender(appender);
    }
    assertThat(sent).isEmpty();
    assertThat(logged.get()).contains("Could not record the escalation notice").doesNotContain("jordan@outside.example")
        .doesNotContain("admin@a.example");
  }

  /** The organization store, with settings that can't be read (the database is down). */
  private static final class FailingSettings implements org.enrollcheck.core.store.OrganizationStore {
    private final InMemoryOrganizationStore inner;

    FailingSettings(InMemoryOrganizationStore inner) {
      this.inner = inner;
    }

    @Override
    public java.util.Optional<OrganizationSettings> settings(OrgId orgId) {
      throw new org.enrollcheck.core.store.StoreUnavailableException("down jordan@outside.example", null);
    }

    @Override
    public org.enrollcheck.core.store.Organization create(String name, String timeZone) {
      return inner.create(name, timeZone);
    }

    @Override
    public org.enrollcheck.core.store.Organization createWithFirstAdmin(String name, java.util.Set<String> plugins,
        String timeZone, java.util.function.Function<OrgId, UserAccount> firstAdmin) {
      return inner.createWithFirstAdmin(name, plugins, timeZone, firstAdmin);
    }

    @Override
    public java.util.Optional<org.enrollcheck.core.store.Organization> find(OrgId orgId) {
      return inner.find(orgId);
    }

    @Override
    public List<org.enrollcheck.core.store.Organization> all() {
      return inner.all();
    }

    @Override
    public java.util.Set<String> enabledPlugins(OrgId orgId) {
      return inner.enabledPlugins(orgId);
    }

    @Override
    public void setPluginEnabled(OrgId orgId, String pluginId, boolean enabled) {
      inner.setPluginEnabled(orgId, pluginId, enabled);
    }

    @Override
    public boolean saveSettings(OrgId orgId, String name, OrganizationSettings settings) {
      return inner.saveSettings(orgId, name, settings);
    }
  }
}
