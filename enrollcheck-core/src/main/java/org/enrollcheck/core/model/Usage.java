package org.enrollcheck.core.model;

/** LLM spend so far: calls, tool steps, tokens and cost (NFR-06). */
public record Usage(int llmCalls, int toolSteps, long inputTokens, long outputTokens, double costUsd) {

  public static final Usage NONE = new Usage(0, 0, 0, 0, 0.0);

  public Usage plus(Usage other) {
    return new Usage(
        llmCalls + other.llmCalls,
        toolSteps + other.toolSteps,
        inputTokens + other.inputTokens,
        outputTokens + other.outputTokens,
        costUsd + other.costUsd);
  }
}
