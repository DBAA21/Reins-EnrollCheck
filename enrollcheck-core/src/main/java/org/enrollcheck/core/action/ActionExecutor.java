package org.enrollcheck.core.action;

import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.store.OrgId;

/**
 * Runs one APPROVED action (FR-18). The session calls it only after an APPROVED decision (NFR-01), on the blocking
 * dispatcher. v1 executors save to an outbox and never send.
 */
public interface ActionExecutor {

  /** Runs the action for this organization; answers where the result went (an outbox file or record). */
  String execute(OrgId orgId, String sessionId, String packetId, Action action) throws java.io.IOException;
}
