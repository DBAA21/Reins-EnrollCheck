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
    Set<String> decided = new HashSet<>();
    for (TrajectoryEvent e : events) {
      Object actionId = e.payload() == null ? null : e.payload().get("actionId");
      if (e.eventType() == EventType.APPROVAL_DECIDED && !decided.add(String.valueOf(actionId))) {
        // Review finding 2: one decision per action; a second one means a decision was applied twice.
        out.add("seq " + e.seq() + ": action " + actionId + " has more than one APPROVAL_DECIDED event");
      }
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

  /** Who decides by policy or by timer, not as a person: these decisions name no user. */
  private static boolean systemDecision(Object decidedBy) {
    String by = String.valueOf(decidedBy);
    return by.startsWith("policy:") || by.startsWith("timer:") || "error".equals(by);
  }

  /**
   * M3 "every approval in the audit log names its user" (FR-16): the APPROVED or REJECTED decisions made by a person
   * that carry no {@code decidedById}. Policy and timer decisions are not a person's and are skipped.
   */
  public static List<String> unnamedDecisions(List<TrajectoryEvent> events) {
    return unnamedDecisions(events, id -> true);
  }

  /**
   * As {@link #unnamedDecisions(List)}, and a {@code decidedById} must also pass {@code isUser}: e.g. an active user
   * of the packet's organization (review finding 15).
   */
  public static List<String> unnamedDecisions(List<TrajectoryEvent> events,
      java.util.function.Predicate<String> isUser) {
    List<String> out = new ArrayList<>();
    for (TrajectoryEvent e : events) {
      if (e.eventType() != EventType.APPROVAL_DECIDED || e.payload() == null
          || systemDecision(e.payload().get("decidedBy"))) {
        continue;
      }
      Object outcome = e.payload().get("outcome");
      if (!"APPROVED".equals(outcome) && !"REJECTED".equals(outcome)) {
        continue;
      }
      Object id = e.payload().get("decidedById");
      if (id == null || String.valueOf(id).isBlank()) {
        out.add("seq " + e.seq() + ": decision on " + e.payload().get("actionId") + " names no user");
      } else if (!isUser.test(String.valueOf(id))) {
        out.add("seq " + e.seq() + ": decision on " + e.payload().get("actionId") + " names " + id
            + ", who is not a user of this organization");
      }
    }
    return out;
  }
}
