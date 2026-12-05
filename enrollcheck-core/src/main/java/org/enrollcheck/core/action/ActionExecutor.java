package org.enrollcheck.core.action;

import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.store.OrgId;

/**
 * Runs one APPROVED action (FR-18). Only {@link ExecutionGate} calls it, after an APPROVED decision (NFR-01), on the blocking
 * dispatcher. v1 executors save to an outbox and never send.
 */
public interface ActionExecutor {

  /** Runs the action for this organization; answers where the result went (an outbox file or record). */
  String execute(OrgId orgId, String sessionId, String packetId, Action action) throws java.io.IOException;

  /**
   * Where this action already went, if it ran before (a re-run after a crash, review finding 3). Executors that can
   * tell answer it; the default can't, and answers empty.
   */
  default java.util.Optional<String> existing(OrgId orgId, String actionId) {
    return java.util.Optional.empty();
  }
}
