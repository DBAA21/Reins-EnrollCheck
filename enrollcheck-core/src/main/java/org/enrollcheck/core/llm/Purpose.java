package org.enrollcheck.core.llm;

/** Why a call is made. Recorded with every LLM event. */
public enum Purpose {
  REVIEWER_EXTRACT,
  REVIEWER_PROPOSE,
  /** A rejected finding goes back to the Reviewer with the Judge's reason (FR-14). */
  REVIEWER_REVISE,
  JUDGE,
  BASELINE
}
