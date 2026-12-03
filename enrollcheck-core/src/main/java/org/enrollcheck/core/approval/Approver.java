package org.enrollcheck.core.approval;

import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.model.Action;

/**
 * Asks a human to approve or reject an action. The console implementation comes first; a web
 * approver can be added later without core changes. Implementations must not block the caller: do
 * any blocking I/O on your own executor and return the stage.
 */
public interface Approver {
  CompletionStage<Decision> decide(String packetId, Action action);

  /** FR-17: the decision on {@code action} is still pending; this is reminder number {@code n}. Must not block. */
  default void remind(String packetId, Action action, int n) {}

  /** FR-17: nobody decided in time; the action is escalated and will not run. Must not block. */
  default void escalated(String packetId, Action action) {}

  /**
   * The request was withdrawn without a decision (the session's backstop timer, or the session stopped): any
   * answer given now is ignored, and the action will not run. Must not block.
   */
  default void cancelled(String packetId, Action action) {}
}
