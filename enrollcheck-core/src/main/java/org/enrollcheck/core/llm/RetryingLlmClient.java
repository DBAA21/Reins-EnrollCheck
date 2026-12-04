package org.enrollcheck.core.llm;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 * Retries retryable failures (429, 5xx, timeouts) with exponential backoff, up to {@code
 * maxAttempts} attempts in total (NFR-04). Delays use a delayed executor, so nothing blocks.
 */
public final class RetryingLlmClient implements LlmClient {

  private final LlmClient delegate;
  private final int maxAttempts;
  private final Duration baseDelay;

  public RetryingLlmClient(LlmClient delegate, int maxAttempts, Duration baseDelay) {
    if (maxAttempts < 1) {
      throw new IllegalArgumentException("maxAttempts must be >= 1");
    }
    this.delegate = delegate;
    this.maxAttempts = maxAttempts;
    this.baseDelay = baseDelay;
  }

  @Override
  public String model() {
    return delegate.model();
  }

  @Override
  public String provider() {
    return delegate.provider();
  }

  @Override
  public CompletionStage<LlmResponse> complete(LlmRequest request) {
    return attempt(request, 1, List.of());
  }

  private CompletionStage<LlmResponse> attempt(LlmRequest request, int n, List<String> failures) {
    CompletionStage<LlmResponse> call;
    try {
      call = delegate.complete(request);
    } catch (RuntimeException e) {
      call = CompletableFuture.failedFuture(e);
    }
    return call.handle((ok, err) -> {
          if (err == null) {
            return CompletableFuture.completedFuture(failures.isEmpty() ? ok : ok.withRetriedFailures(failures));
          }
          Throwable cause = unwrap(err);
          List<String> soFar = new ArrayList<>(failures);
          soFar.add(String.valueOf(cause.getMessage()));
          if (cause instanceof LlmCallException lce && lce.retryable() && n < maxAttempts) {
            long delayMs = baseDelay.toMillis() * (1L << (n - 1));
            var delayed = CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS);
            return CompletableFuture.supplyAsync(() -> null, delayed)
                .thenCompose(ignored -> attempt(request, n + 1, soFar));
          }
          if (cause instanceof LlmCallException lce) {
            lce.withEarlierFailures(failures);
          }
          return CompletableFuture.<LlmResponse>failedFuture(cause);
        })
        .thenCompose(stage -> stage);
  }

  static Throwable unwrap(Throwable t) {
    while (t instanceof CompletionException && t.getCause() != null) {
      t = t.getCause();
    }
    return t;
  }
}
