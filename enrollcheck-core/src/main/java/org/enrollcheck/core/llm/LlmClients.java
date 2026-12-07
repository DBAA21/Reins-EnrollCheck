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
      // The platform default (LM-02) is Anthropic; OpenAI-compatible servers are organization connections.
      case ModelConnection.ANTHROPIC -> AnthropicLlmClient.fromEnv(connection, requestTimeout);
      default -> throw unsupported(connection);
    };
  }

  /**
   * The client for an organization's own connection (LM-03), with its decrypted key (null when the server needs
   * none). Never reads the platform's key from the environment.
   */
  public static LlmClient create(ModelConnection connection, String apiKey, Duration requestTimeout) {
    if (connection.modelId().isBlank()) {
      throw new IllegalStateException("The connection names no model.");
    }
    return switch (connection.provider()) {
      // LM-08: an organization's Anthropic connection goes to Anthropic's own endpoint. The SDK's HTTP client follows
      // redirects and can't be told not to, so an organization-chosen address would get around the address check.
      case ModelConnection.ANTHROPIC -> {
        if (connection.baseUrl() != null) {
          throw new IllegalStateException(ANTHROPIC_NO_BASE_URL);
        }
        yield AnthropicLlmClient.withKey(connection, apiKey, requestTimeout);
      }
      case ModelConnection.OPENAI_COMPATIBLE -> new OpenAiCompatibleLlmClient(connection, apiKey, requestTimeout,
          HTTP);
      default -> throw unsupported(connection);
    };
  }

  /** Why an organization's Anthropic connection can't name a base URL. */
  public static final String ANTHROPIC_NO_BASE_URL =
      "An Anthropic connection uses Anthropic's own address. Leave the base URL empty.";

  /** One HTTP client for every OpenAI-compatible connection; it never follows redirects (LM-08). */
  private static final java.net.http.HttpClient HTTP = java.net.http.HttpClient.newBuilder()
      .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
      .connectTimeout(Duration.ofSeconds(10)).build();

  private static IllegalStateException unsupported(ModelConnection connection) {
    return new IllegalStateException("There is no adapter for the model provider \"" + connection.provider()
        + "\". Supported: " + ModelConnection.ANTHROPIC + ", " + ModelConnection.OPENAI_COMPATIBLE + ".");
  }
}
