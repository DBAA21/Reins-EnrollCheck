package org.enrollcheck.core.model;

import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * One detected issue. Every finding carries a type, a requirement, a plain-language summary, citations and
 * evidence (FR-10). {@code summary} is the one sentence staff read; {@code description} is the detail.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Finding(
    String findingId,
    String requirementId,
    String ruleId,
    FindingType type,
    Origin origin,
    String summary,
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
    if (summary == null) {
      // A report.json written before findings had a summary (FR-10, reopened M1) still loads.
      summary = description;
    }
    Objects.requireNonNull(status, "status");
    evidence = List.copyOf(evidence);
    citations = List.copyOf(citations);
  }

  /** For test fixtures that don't care about the wording: the summary is the description. Not for main code. */
  public Finding(String findingId, String requirementId, String ruleId, FindingType type, Origin origin,
      String description, List<Evidence> evidence, List<Citation> citations, FindingStatus status,
      String verdictReason) {
    this(findingId, requirementId, ruleId, type, origin, description, description, evidence, citations, status,
        verdictReason);
  }

  public Finding withVerdict(FindingStatus newStatus, String reason) {
    return new Finding(
        findingId, requirementId, ruleId, type, origin, summary, description, evidence, citations,
        newStatus, reason);
  }
}
