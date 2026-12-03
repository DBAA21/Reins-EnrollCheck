package org.enrollcheck.core.approval;

import java.util.Objects;

/**
 * A human's answer to one approval request. {@code editedDraft}, when not null, replaces the action's draft before it
 * runs (FR-19); it is logged with the decision.
 */
public record Decision(Outcome outcome, String decidedBy, String reason, String editedDraft) {

  public Decision(Outcome outcome, String decidedBy, String reason) {
    this(outcome, decidedBy, reason, null);
  }

  public enum Outcome {
    APPROVED,
    REJECTED
  }

  public Decision {
    Objects.requireNonNull(outcome, "outcome");
    Objects.requireNonNull(decidedBy, "decidedBy");
  }

  /** Approved with the draft as the person edited it (FR-19). */
  public static Decision approvedWithEdit(String by, String editedDraft) {
    return new Decision(Outcome.APPROVED, by, null, editedDraft);
  }

  public static Decision approved(String by) {
    return new Decision(Outcome.APPROVED, by, null);
  }

  public static Decision rejected(String by, String reason) {
    return new Decision(Outcome.REJECTED, by, reason);
  }
}
