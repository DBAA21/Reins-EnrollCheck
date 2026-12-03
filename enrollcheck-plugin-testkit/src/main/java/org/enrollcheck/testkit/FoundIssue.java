package org.enrollcheck.testkit;

import java.util.List;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;

/** One finding, as plugin tests see it; {@code status} is PROPOSED, VERIFIED, REJECTED or UNVERIFIED. */
public record FoundIssue(
    String requirementId,
    String ruleId,
    FindingType type,
    String summary,
    String description,
    List<Evidence> evidence,
    List<CitationRef> citations,
    String status) {

  public FoundIssue {
    evidence = List.copyOf(evidence);
    citations = List.copyOf(citations);
  }
}
