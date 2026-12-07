package org.enrollcheck.web;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.notify.Notice;
import org.enrollcheck.core.notify.Notifier;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.enrollcheck.core.store.UserStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * FR-17, DR-10: when a document request is escalated, the organization's active Org admins get a notice through the
 * Notifier (v1: the outbox, never sent). The notice names no applicant and quotes no document; it points to the
 * Approvals screen. Work runs on its own thread, never on the Akka thread that reported the escalation. After a restart
 * the ApprovalActor reports every still-escalated request again; the notice key {@code escalation:<actionId>} keeps
 * that to one notice per request (review finding 10).
 */
@Component
public class EscalationNotices implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(EscalationNotices.class);

  static final String SUBJECT = "A document request needs an Org admin";

  private final UserStore users;
  private final Notifier notifier;
  private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "escalation-notices");
    t.setDaemon(true);
    return t;
  });

  public EscalationNotices(WebApprover approver, UserStore users, Notifier notifier) {
    this.users = users;
    this.notifier = notifier;
    approver.onEscalation((orgId, packetId, action) -> worker.execute(() -> notify(orgId, packetId, action)));
  }

  void notify(OrgId orgId, String packetId, Action action) {
    org.slf4j.MDC.put(RequestLogContext.ORG_ID, orgId.toString());  // DR-07
    try {
      List<String> admins = users.list(orgId).stream()
          .filter(u -> u.role() == Role.ORG_ADMIN && u.active()).map(UserAccount::email).toList();
      if (admins.isEmpty()) {
        log.warn("No active Org admin to tell about an escalated request (packet {})", packetId);
        return;
      }
      notifier.send(new Notice(orgId, "escalation:" + action.actionId(), "escalation", admins, SUBJECT,
          "A document request waited for a decision and nobody approved or rejected it in time, so it was "
              + "escalated. It is not sent unless an Org admin approves it.\n\nOpen EnrollCheck, go to Approvals, "
              + "and approve or reject it.\n\nPacket: " + packetId, packetId));
    } catch (RuntimeException e) {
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
