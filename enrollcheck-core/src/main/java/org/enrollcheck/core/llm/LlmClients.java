package org.enrollcheck.core.llm;

import java.time.Duration;

/**
 * Builds the client for a {@link ModelConnection} (LM-01, LM-02). Callers name a connection, never an adapter class,
 * so a new provider is one adapter plus a case here.
 */
public final class LlmClients {

  private LlmClients() {}

  /**
   * The client for {@code connection}. Fails with a plain message when no model is configured or the provider has no
   * adapter yet.
   */
  public static LlmClient create(ModelConnection connection, Duration requestTimeout) {
    if (connection.modelId().isBlank()) {
      throw new IllegalStateException(
          "No model is configured. Set ENROLLCHECK_LLM_MODEL to the platform default model's id.");
    }
    return switch (connection.provider()) {
      case "anthropic" -> AnthropicLlmClient.fromEnv(connection, requestTimeout);
      default -> throw new IllegalStateException("There is no adapter for the model provider \""
          + connection.provider() + "\" yet. Supported: anthropic.");
    };
  }
}
