package org.enrollcheck.core.model;

import java.util.Objects;

/** The rule and regulation passage a finding rests on (SPEC section 2). */
public record Citation(String ruleId, String chunkId, String section) {
  public Citation {
    Objects.requireNonNull(ruleId, "ruleId");
    Objects.requireNonNull(chunkId, "chunkId");
    Objects.requireNonNull(section, "section");
  }
}
