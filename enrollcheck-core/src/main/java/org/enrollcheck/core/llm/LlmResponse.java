package org.enrollcheck.core.llm;

import java.util.List;
import java.util.Objects;

/**
 * A model reply: content, why it stopped, the model actually served, and token usage.
 * {@code retriedFailures} lists the failed attempts a retrying client made before this one, so every
 * call made can be logged (FR-20).
 */
public record LlmResponse(
    List<ContentBlock> content,
    StopReason stopReason,
    String model,
    long inputTokens,
    long outputTokens,
    long cacheReadTokens,
    Object providerPayload,
    List<String> retriedFailures) {

  public LlmResponse {
    content = List.copyOf(content);
    Objects.requireNonNull(stopReason, "stopReason");
    Objects.requireNonNull(model, "model");
    retriedFailures = List.copyOf(retriedFailures);
  }

  /** A response from a single attempt. */
  public LlmResponse(
      List<ContentBlock> content, StopReason stopReason, String model, long inputTokens, long outputTokens,
      long cacheReadTokens, Object providerPayload) {
    this(content, stopReason, model, inputTokens, outputTokens, cacheReadTokens, providerPayload, List.of());
  }

  /** The same response, noting failed attempts that came before it. */
  public LlmResponse withRetriedFailures(List<String> failures) {
    return new LlmResponse(content, stopReason, model, inputTokens, outputTokens, cacheReadTokens, providerPayload,
        failures);
  }

  public List<ContentBlock.ToolUse> toolUses() {
    return content.stream()
        .filter(ContentBlock.ToolUse.class::isInstance)
        .map(ContentBlock.ToolUse.class::cast)
        .toList();
  }

  public LlmMessage.Assistant asAssistantTurn() {
    return new LlmMessage.Assistant(content, providerPayload);
  }
}
