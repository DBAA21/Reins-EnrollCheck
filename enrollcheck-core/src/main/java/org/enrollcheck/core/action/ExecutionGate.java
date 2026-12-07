package org.enrollcheck.core.action;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.store.OrgId;

/**
 * The one place that calls {@link ActionExecutor#execute} (NFR-01, FR-18; an ArchUnit rule keeps it that way). Both
 * the waiting session and the durable ApprovalActor run approved actions through it, after they have confirmed the
 * APPROVED decision in the audit log. It refuses an action that isn't APPROVED or whose type the plugin doesn't list,
 * and it is idempotent per action: an action already in the outbox (a re-run after a crash) answers the existing
 * reference instead of a second entry.
 */
public final class ExecutionGate {

  private ExecutionGate() {}

  /** Runs one approved action, or answers where it already went. Blocks; call it on the blocking dispatcher. */
  public static String execute(ActionExecutor executor, OrgId orgId, String sessionId, String packetId,
      Action approved, Set<String> listedTypes) throws IOException {
    if (approved.status() != ActionStatus.APPROVED) {
      throw new IllegalStateException("action " + approved.actionId() + " is " + approved.status() + ", not APPROVED");
    }
    if (!listedTypes.contains(approved.actionType())) {
      throw new IllegalStateException("action type " + approved.actionType() + " is not listed by the plugin");
    }
    Optional<String> earlier = executor.existing(orgId, approved.actionId());
    if (earlier.isPresent()) {
      return earlier.get();
    }
    try {
      return executor.execute(orgId, sessionId, packetId, approved);
    } catch (IllegalStateException alreadyThere) {
      // Another run of this action got there first, or an earlier insert committed although its answer was lost.
      return executor.existing(orgId, approved.actionId()).orElseThrow(() -> alreadyThere);
    }
  }

  /** NFR-01: the audit log holds an APPROVED decision for this action. {@code events}: the session's log. */
  public static boolean approvedInAudit(List<TrajectoryEvent> events, String actionId) {
    return events.stream().anyMatch(e -> e.eventType() == EventType.APPROVAL_DECIDED && e.payload() != null
        && actionId.equals(String.valueOf(e.payload().get("actionId")))
        && "APPROVED".equals(e.payload().get("outcome")));
  }

  /** The audit log already records this action as executed (so a re-run doesn't log it twice). */
  public static boolean executedInAudit(List<TrajectoryEvent> events, String actionId) {
    return events.stream().anyMatch(e -> e.eventType() == EventType.ACTION_EXECUTED && e.payload() != null
        && actionId.equals(String.valueOf(e.payload().get("actionId"))));
  }
}
