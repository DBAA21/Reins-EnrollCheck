package org.enrollcheck.api;

import java.util.List;
import java.util.Objects;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;

/** What a rule reports before the core turns it into a cited Finding. */
public record CandidateFinding(FindingType type, String description, List<Evidence> evidence) {
  public CandidateFinding {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(description, "description");
    evidence = List.copyOf(evidence);
    if (evidence.isEmpty()) {
      throw new IllegalArgumentException("a finding needs at least one piece of evidence");
    }
  }
}
