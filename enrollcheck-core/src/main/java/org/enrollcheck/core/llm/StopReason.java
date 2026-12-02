package org.enrollcheck.core.llm;

/** Why the model stopped. REFUSAL and MAX_TOKENS are failures the caller must not read past. */
public enum StopReason {
  END_TURN,
  TOOL_USE,
  MAX_TOKENS,
  REFUSAL,
  OTHER
}
