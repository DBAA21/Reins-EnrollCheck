package org.enrollcheck.web;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.enrollcheck.core.approval.ApprovalListener;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.store.OrgId;
import org.springframework.stereotype.Component;

/**
 * The web side of approvals in hand-off mode (FR-16, FR-17, DR-11). Requests, their timers and decisions live in the
 * approval store and the core's durable ApprovalActor; this class keeps no requests in memory. It is the actor's
 * {@link ApprovalListener}: every stored change is passed on to the packet status (PacketService) and every escalation
 * to the Org admins' notice (EscalationNotices). The organization always comes from the stored request.
 *
 * <p>The actor may report changes while the app is still starting (its reload); they are held until a listener is
 * registered, then passed on in order.
 */
@Component
public class WebApprover implements ApprovalListener {

  /** Told when a request is escalated. Called on an Akka thread: it must hand any blocking work elsewhere. */
  @FunctionalInterface
  public interface EscalationListener {
    void escalated(OrgId orgId, String packetId, Action action);

    /**
     * With the time of the event (DR-17, line S): when the request became due for escalation, from the stored row, so a
     * notice reported again after a restart names the same time. By default the time is not used.
     */
    default void escalated(OrgId orgId, String packetId, Action action, java.time.Instant escalatedAt) {
      escalated(orgId, packetId, action);
    }
  }

  private EscalationListener onEscalation;
  private Consumer<PendingApproval> onChange;
  private final List<PendingApproval> heldEscalations = new ArrayList<>();
  private final List<PendingApproval> heldChanges = new ArrayList<>();

  /** Who is told about escalations (EscalationNotices). Escalations reported before now are passed on first. */
  public void onEscalation(EscalationListener listener) {
    List<PendingApproval> held;
    synchronized (this) {
      onEscalation = listener;
      held = List.copyOf(heldEscalations);
      heldEscalations.clear();
    }
    held.forEach(r -> listener.escalated(r.orgId(), r.packetId(), r.action(), r.nextDueAt()));
  }

  /** Who is told about every stored change (the packet status). Changes reported before now are passed on first. */
  public void onChange(Consumer<PendingApproval> listener) {
    List<PendingApproval> held;
    synchronized (this) {
      onChange = listener;
      held = List.copyOf(heldChanges);
      heldChanges.clear();
    }
    held.forEach(listener);
  }

  private void changed(PendingApproval row) {
    Consumer<PendingApproval> l;
    synchronized (this) {
      l = onChange;
      if (l == null) {
        heldChanges.add(row);
        return;
      }
    }
    l.accept(row);
  }

  @Override
  public void opened(PendingApproval row) {
    changed(row);
  }

  @Override
  public void reminded(PendingApproval row) {
    changed(row);
  }

  @Override
  public void escalated(PendingApproval row) {
    changed(row);
    EscalationListener l;
    synchronized (this) {
      l = onEscalation;
      if (l == null) {
        heldEscalations.add(row);
        return;
      }
    }
    // An escalated row keeps the due time that escalated it: the time of the event, not of this call.
    l.escalated(row.orgId(), row.packetId(), row.action(), row.nextDueAt());
  }

  @Override
  public void decided(PendingApproval row) {
    changed(row);
  }

  @Override
  public void executed(PendingApproval row) {
    changed(row);
  }

  @Override
  public void failed(PendingApproval row) {
    changed(row);
  }

  @Override
  public void revised(PendingApproval row) {
    changed(row);
  }

  @Override
  public void withdrawn(PendingApproval row) {
    changed(row);
  }
}
