package org.enrollcheck.core.llm;

/** Why a call is made. Recorded with every LLM event. */
public enum Purpose {
  REVIEWER_EXTRACT,
  REVIEWER_PROPOSE,
  JUDGE,
  BASELINE
}
