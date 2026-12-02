package org.enrollcheck.core.approval;

import java.util.Objects;

/** A human's answer to one approval request. */
public record Decision(Outcome outcome, String decidedBy, String reason) {

  public enum Outcome {
    APPROVED,
    REJECTED
  }

  public Decision {
    Objects.requireNonNull(outcome, "outcome");
    Objects.requireNonNull(decidedBy, "decidedBy");
  }

  public static Decision approved(String by) {
    return new Decision(Outcome.APPROVED, by, null);
  }

  public static Decision rejected(String by, String reason) {
    return new Decision(Outcome.REJECTED, by, reason);
  }
}
