package org.enrollcheck.api;

import java.util.List;
import java.util.Objects;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;

/**
 * What a rule reports before the core turns it into a cited Finding. {@code summary} is the one plain
 * sentence staff read (FR-10); when it is null the core writes one from the finding type and the
 * requirement's document type label. {@code description} is the technical detail.
 */
public record CandidateFinding(FindingType type, String summary, String description, List<Evidence> evidence) {
  public CandidateFinding {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(description, "description");
    if (summary != null && summary.isBlank()) {
      throw new IllegalArgumentException("a summary, when given, must not be blank");
    }
    evidence = List.copyOf(evidence);
    if (evidence.isEmpty()) {
      throw new IllegalArgumentException("a finding needs at least one piece of evidence");
    }
  }

  /** Without a summary of its own (api 1.0 shape): the core writes it. */
  public CandidateFinding(FindingType type, String description, List<Evidence> evidence) {
    this(type, null, description, evidence);
  }
}
