package org.enrollcheck.core.store;

import java.util.List;
import org.enrollcheck.core.model.TrajectoryEvent;

/**
 * Where a session's audit log goes (FR-20, FR-21): the web app writes to the audit store (PostgreSQL, insert-only,
 * DS-02); the CLI and tests write JSONL files ({@code JsonlAuditSink}). Calls block; the TrajectoryLogger makes them
 * on the blocking dispatcher (DS-04).
 */
public interface AuditSink {

  /**
   * Appends one event. A failure throws (after the store's own retries), and the session then can't report success.
   */
  void append(OrgId orgId, TrajectoryEvent event);

  /** A human-readable pointer to this session's log, kept in the report (a file path, or {@code audit:<sessionId>}). */
  String location(OrgId orgId, String sessionId);

  /** This session's events in order; empty when there are none. */
  List<TrajectoryEvent> events(OrgId orgId, String sessionId);
}
