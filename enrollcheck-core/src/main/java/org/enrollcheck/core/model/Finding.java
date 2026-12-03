package org.enrollcheck.core.model;

import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/** One detected issue. Every finding carries a type, a requirement, citations and evidence (FR-10). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Finding(
    String findingId,
    String requirementId,
    String ruleId,
    FindingType type,
    Origin origin,
    String description,
    List<Evidence> evidence,
    List<Citation> citations,
    FindingStatus status,
    String verdictReason) {

  public Finding {
    Objects.requireNonNull(findingId, "findingId");
    Objects.requireNonNull(requirementId, "requirementId");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(origin, "origin");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    evidence = List.copyOf(evidence);
    citations = List.copyOf(citations);
  }

  public Finding withVerdict(FindingStatus newStatus, String reason) {
    return new Finding(
        findingId, requirementId, ruleId, type, origin, description, evidence, citations,
        newStatus, reason);
  }
}
