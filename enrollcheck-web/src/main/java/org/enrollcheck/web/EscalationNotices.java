package org.enrollcheck.web;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.notify.Notice;
import org.enrollcheck.core.notify.Notifier;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.enrollcheck.core.store.UserStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * FR-17, DR-10: when a document request is escalated, the organization's active Org admins get a notice through the
 * Notifier (v1: the outbox, never sent). When the organization set an escalation contact (Settings, line S), the contact
 * gets the same notice too, in one notice with the admins (de-duplicated without case); when the contact is not one of
 * the organization's active Org admins, the notice adds that only an Org admin can decide. The notice names no applicant and quotes no document;
 * it points to the Approvals screen and says when the request escalated, in the organization's zone (DR-17). That time
 * comes from the stored request (its escalation due time), never from a clock when the notice is written. Work runs on
 * its own thread, never on the Akka thread that reported the escalation. After a restart the ApprovalActor reports
 * every still-escalated request again; the notice key {@code escalation:<actionId>} keeps that to one notice per
 * request (review finding 10), so the recipients and time of the first notice stay.
 */
@Component
public class EscalationNotices implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(EscalationNotices.class);

  static final String SUBJECT = "A document request needs an Org admin";

  private final UserStore users;
  private final Notifier notifier;
  /** The escalation contact and zone; null without them (tests), which tells the admins only, in UTC. */
  private final OrganizationStore orgs;
  private final OrgTime time;
  private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "escalation-notices");
    t.setDaemon(true);
    return t;
  });

  /** Without an escalation contact or organization zone: the active Org admins, with times in UTC. */
  public EscalationNotices(WebApprover approver, UserStore users, Notifier notifier) {
    this(approver, users, notifier, null, null);
  }

  @Autowired
  public EscalationNotices(WebApprover approver, UserStore users, Notifier notifier, OrganizationStore orgs,
      OrgTime time) {
    this.users = users;
    this.notifier = notifier;
    this.orgs = orgs;
    this.time = time;
    approver.onEscalation(new WebApprover.EscalationListener() {
      @Override
      public void escalated(OrgId orgId, String packetId, Action action) {
        escalated(orgId, packetId, action, null);
      }

      @Override
      public void escalated(OrgId orgId, String packetId, Action action, Instant escalatedAt) {
        worker.execute(() -> EscalationNotices.this.notify(orgId, packetId, action, escalatedAt));
      }
    });
  }

  /** {@code escalatedAt}: when the request escalated, from the stored request; null leaves the time out. */
  void notify(OrgId orgId, String packetId, Action action, Instant escalatedAt) {
    org.slf4j.MDC.put(RequestLogContext.ORG_ID, orgId.toString());  // DR-07
    try {
      List<UserAccount> members = users.list(orgId);
      List<String> to = new ArrayList<>(members.stream()
          .filter(u -> u.role() == Role.ORG_ADMIN && u.active()).map(UserAccount::email).toList());
      OrganizationSettings settings = orgs == null ? OrganizationSettings.NONE
          : orgs.settings(orgId).orElse(OrganizationSettings.NONE);
      String contact = settings.escalationContactEmail();
      boolean outsider = false;
      if (contact != null && !contact.isBlank()) {
        if (to.stream().noneMatch(e -> e.equalsIgnoreCase(contact))) {
          to.add(contact);
        }
        // Not one of the organization's active Org admins: an outsider or a Staff user, who can't decide it.
        outsider = members.stream().noneMatch(u -> u.active() && u.role() == Role.ORG_ADMIN
            && u.email().equalsIgnoreCase(contact));
      }
      if (to.isEmpty()) {
        log.warn("No active Org admin or escalation contact to tell about an escalated request (packet {})", packetId);
        return;
      }
      StringBuilder body = new StringBuilder("A document request waited for a decision and nobody approved or rejected "
          + "it in time, so it was escalated. It is not sent unless an Org admin approves it.");
      if (escalatedAt != null) {
        ZoneId zone = time == null ? ZoneOffset.UTC : time.zoneOf(settings);
        body.append("\n\nEscalated on ").append(OrgTime.format(escalatedAt, zone)).append('.');
      }
      body.append("\n\nOpen EnrollCheck, go to Approvals, and approve or reject it.");
      if (outsider) {
        body.append("\n\nYou get this notice as the organization's escalation contact. Only an Org admin can approve "
            + "or reject the request; if you aren't one, ask an Org admin to open Approvals.");
      }
      body.append("\n\nPacket: ").append(packetId);
      notifier.send(new Notice(orgId, "escalation:" + action.actionId(), "escalation", List.copyOf(to), SUBJECT,
          body.toString(), packetId));
    } catch (RuntimeException e) {
      // No recipient address in the log (DR-07).
      log.error("Could not record the escalation notice for packet {}: {}", packetId, e.getClass().getSimpleName());
    } finally {
      org.slf4j.MDC.remove(RequestLogContext.ORG_ID);
    }
  }

  @Override
  public void destroy() throws InterruptedException {
    worker.shutdown();
    // A notice already queued is written before the database pool closes.
    if (!worker.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
      log.warn("Escalation notices still queued at shutdown were not recorded");
    }
  }
}
