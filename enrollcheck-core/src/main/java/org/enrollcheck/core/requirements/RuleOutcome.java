package org.enrollcheck.core.requirements;

/** Result of one rule on one packet. */
public enum RuleOutcome {
  PASS,
  FAIL,
  /** The requirement's appliesWhen is false for this applicant (FR-05). */
  NOT_APPLICABLE,
  /** An earlier presence check failed, so there is no document to check. */
  SKIPPED,
  /** The standard check kind is declared but not built (no standard kind is in this state since M2). */
  NOT_IMPLEMENTED,
  /**
   * The check could not decide: a field it needs was not extracted, or a date could not be read.
   * No finding is produced; the reason is in {@link RuleResult#notes()} and the trajectory.
   */
  INDETERMINATE
}
