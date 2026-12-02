package org.enrollcheck.core.model;

/** Per-session caps on LLM calls, tool steps and cost (NFR-06). */
public record Budget(int maxLlmCalls, int maxToolSteps, double maxCostUsd) {

  /** Which cap {@code used} has reached, or null if none. A cap is reached when used >= max. */
  public String exceededBy(Usage used) {
    if (used.llmCalls() >= maxLlmCalls) {
      return "llm-calls (" + used.llmCalls() + "/" + maxLlmCalls + ")";
    }
    if (used.toolSteps() >= maxToolSteps) {
      return "tool-steps (" + used.toolSteps() + "/" + maxToolSteps + ")";
    }
    if (used.costUsd() >= maxCostUsd) {
      return String.format("cost-usd (%.4f/%.2f)", used.costUsd(), maxCostUsd);
    }
    return null;
  }
}
