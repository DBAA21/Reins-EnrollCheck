package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;

/**
 * The audit log store (FR-21, DS-02): insert-only. A session's own events come through {@link AuditSink#append}; a
 * person's later mark on a finished session (a dismissal, a review mark, a reveal) gets the next seq here.
 */
public interface AuditStore extends AuditSink {

  /** Appends one event after the session's last one; answers it with its seq. */
  TrajectoryEvent appendNext(OrgId orgId, String sessionId, String actor, EventType type, Map<String, Object> payload,
      Instant at);
}
