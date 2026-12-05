package org.enrollcheck.core.llm;

/** The two places a review calls a model (LM-03): each can have its own connection. */
public enum ModelRole {
  REVIEWER,
  JUDGE
}
