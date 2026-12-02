package org.enrollcheck.core.model;

/** Where a finding came from: a deterministic rule, or the LLM Reviewer. */
public enum Origin {
  RULE,
  LLM
}
