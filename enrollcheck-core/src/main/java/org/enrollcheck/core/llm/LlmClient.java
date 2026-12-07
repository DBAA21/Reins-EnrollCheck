package org.enrollcheck.core.llm;

import java.util.concurrent.CompletionStage;

/**
 * The only way the core talks to a language model. Nothing else calls the Claude API. Calls are
 * asynchronous so actors can use pipeToSelf and never block. A failed stage carries an
 * {@link LlmCallException}.
 */
public interface LlmClient {
  CompletionStage<LlmResponse> complete(LlmRequest request);

  /** The model id this client is configured for (recorded in trajectories and reports). */
  String model();

  /** Releases the client's connections. Most clients hold none; never close one a running review still uses. */
  default void close() {}

  /** The provider behind {@link #model()}, such as {@code anthropic} (LM-09, NFR-07). */
  default String provider() {
    return "unknown";
  }
}
