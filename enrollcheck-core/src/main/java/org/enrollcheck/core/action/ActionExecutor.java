package org.enrollcheck.core.action;

import java.io.IOException;
import java.nio.file.Path;
import org.enrollcheck.core.model.Action;

/**
 * Runs an APPROVED action (FR-18). The session calls it only after an APPROVED decision for that
 * action (NFR-01). Implementations may block: the session runs them on the blocking dispatcher.
 */
public interface ActionExecutor {

  /** Runs the action and returns where its output went. */
  Path execute(String sessionId, String packetId, Action action) throws IOException;
}
