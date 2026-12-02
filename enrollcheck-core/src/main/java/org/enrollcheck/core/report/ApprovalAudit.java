package org.enrollcheck.core.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.util.Json;

/**
 * NFR-01 / FR-16: every ACTION_EXECUTED event needs an earlier APPROVAL_DECIDED event with outcome
 * APPROVED for the same actionId, and one approval allows one execution. Used by tests and by the
 * eval over every trajectory.
 */
public final class ApprovalAudit {

  private ApprovalAudit() {}

  public static List<String> violations(Path trajectoryJsonl) throws IOException {
    List<TrajectoryEvent> events = new ArrayList<>();
    for (String line : Files.readAllLines(trajectoryJsonl)) {
      if (!line.isBlank()) {
        events.add(Json.mapper().readValue(line, TrajectoryEvent.class));
      }
    }
    return violations(events);
  }

  /** {@code events} in seq order, as written. */
  public static List<String> violations(List<TrajectoryEvent> events) {
    List<String> out = new ArrayList<>();
    Map<String, Long> approvedAt = new HashMap<>();
    Set<String> executed = new HashSet<>();
    for (TrajectoryEvent e : events) {
      Object actionId = e.payload() == null ? null : e.payload().get("actionId");
      if (e.eventType() == EventType.APPROVAL_DECIDED && "APPROVED".equals(e.payload().get("outcome"))) {
        approvedAt.putIfAbsent(String.valueOf(actionId), e.seq());
      } else if (e.eventType() == EventType.ACTION_EXECUTED) {
        String id = String.valueOf(actionId);
        if (!approvedAt.containsKey(id)) {
          out.add("seq " + e.seq() + ": action " + id + " executed without an earlier APPROVED decision");
        } else if (!executed.add(id)) {
          out.add("seq " + e.seq() + ": action " + id + " executed more than once");
        }
      }
    }
    return out;
  }
}
