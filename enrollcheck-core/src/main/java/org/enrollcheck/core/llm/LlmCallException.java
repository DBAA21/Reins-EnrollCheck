package org.enrollcheck.core.llm;

import java.util.List;

/** A failed LLM call. {@link #retryable()} is true for rate limits, 5xx and timeouts (NFR-04). */
public class LlmCallException extends RuntimeException {

  public enum Kind {
    RATE_LIMIT,
    SERVER,
    TIMEOUT,
    REFUSAL,
    TRUNCATED,
    INVALID_REQUEST,
    INVALID_OUTPUT,
    OTHER
  }

  private final Kind kind;
  private List<String> earlierFailures = List.of();

  public LlmCallException(Kind kind, String message) {
    super(kind + ": " + message);
    this.kind = kind;
  }

  public LlmCallException(Kind kind, String message, Throwable cause) {
    super(kind + ": " + message, cause);
    this.kind = kind;
  }

  public Kind kind() {
    return kind;
  }

  /** Failed attempts before this final one (set by {@link RetryingLlmClient}). */
  public List<String> earlierFailures() {
    return earlierFailures;
  }

  LlmCallException withEarlierFailures(List<String> failures) {
    this.earlierFailures = List.copyOf(failures);
    return this;
  }

  public boolean retryable() {
    return kind == Kind.RATE_LIMIT || kind == Kind.SERVER || kind == Kind.TIMEOUT;
  }
}
