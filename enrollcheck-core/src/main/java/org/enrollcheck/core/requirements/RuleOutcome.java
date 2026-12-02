package org.enrollcheck.core.requirements;

/** Result of one rule on one packet. */
public enum RuleOutcome {
  PASS,
  FAIL,
  /** The requirement's appliesWhen is false for this applicant (FR-05). */
  NOT_APPLICABLE,
  /** An earlier presence check failed, so there is no document to check. */
  SKIPPED,
  /** The standard check kind is declared but not built yet (lands in M2). */
  NOT_IMPLEMENTED
}
