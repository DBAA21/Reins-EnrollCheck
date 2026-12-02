package org.enrollcheck.core.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** What a session returns: findings, actions, counts and the trajectory path (FR-22, FR-23). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReviewReport(
    String sessionId,
    String packetId,
    String pluginId,
    SessionStatus status,
    String error,
    String model,
    Instant startedAt,
    Instant finishedAt,
    List<Finding> findings,
    List<Action> actions,
    Map<String, Integer> counts,
    Usage usage,
    String trajectoryPath) {

  public ReviewReport {
    findings = List.copyOf(findings);
    actions = List.copyOf(actions);
    counts = Map.copyOf(counts);
  }
}
