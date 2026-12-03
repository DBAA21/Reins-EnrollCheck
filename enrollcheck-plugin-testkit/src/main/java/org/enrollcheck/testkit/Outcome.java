package org.enrollcheck.testkit;

/** The outcome of one rule on one packet, as plugin tests see it. Mirrors the core's rule outcomes. */
public enum Outcome {
  PASS,
  FAIL,
  /** The requirement's appliesWhen is false for this applicant (FR-05). */
  NOT_APPLICABLE,
  /** An earlier presence check failed, so there is no document to check. */
  SKIPPED,
  NOT_IMPLEMENTED,
  /** A needed field was not extracted, or a date could not be read; see {@link RuleCheck#notes()}. */
  INDETERMINATE
}
