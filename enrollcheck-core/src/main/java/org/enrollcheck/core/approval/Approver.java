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
}
