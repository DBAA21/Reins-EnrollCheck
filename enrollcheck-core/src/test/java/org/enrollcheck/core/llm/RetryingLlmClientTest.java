package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.junit.jupiter.api.Test;

/** NFR-04: 429, 5xx and timeouts retry with backoff, at most 3 attempts; other failures don't retry. */
class RetryingLlmClientTest {

  private static final LlmRequest REQ =
      new LlmRequest(Purpose.REVIEWER_EXTRACT, "sys", java.util.List.of(LlmMessage.User.text("hi")), java.util.List.of(), 100);

  private static LlmResponse get(LlmClient c) throws Exception {
    return c.complete(REQ).toCompletableFuture().get(5, TimeUnit.SECONDS);
  }

  @Test
  void retriesRetryableFailuresThenSucceeds() throws Exception {
    var fake = new FakeLlmClient()
        .thenFail(LlmCallException.Kind.RATE_LIMIT)
        .thenFail(LlmCallException.Kind.SERVER)
        .thenRespond(FakeLlmClient.endTurn("ok"));
    var client = new RetryingLlmClient(fake, 3, Duration.ofMillis(20));

    long start = System.nanoTime();
    var r = get(client);
    long elapsedMs = (System.nanoTime() - start) / 1_000_000;

    assertThat(r.stopReason()).isEqualTo(StopReason.END_TURN);
    assertThat(fake.callCount()).isEqualTo(3);
    assertThat(elapsedMs).as("backoff 20ms + 40ms").isGreaterThanOrEqualTo(60);
  }

  @Test
  void givesUpAfterMaxAttempts() {
    var fake = new FakeLlmClient().failTimes(5, LlmCallException.Kind.TIMEOUT);
    var client = new RetryingLlmClient(fake, 3, Duration.ofMillis(1));

    assertThatThrownBy(() -> get(client))
        .isInstanceOf(ExecutionException.class)
        .cause().isInstanceOfSatisfying(LlmCallException.class,
            e -> assertThat(e.kind()).isEqualTo(LlmCallException.Kind.TIMEOUT));
    assertThat(fake.callCount()).isEqualTo(3);
  }

  @Test
  void doesNotRetryNonRetryableFailures() {
    var fake = new FakeLlmClient().thenFail(LlmCallException.Kind.INVALID_REQUEST);
    var client = new RetryingLlmClient(fake, 3, Duration.ofMillis(1));

    assertThatThrownBy(() -> get(client)).cause().isInstanceOf(LlmCallException.class);
    assertThat(fake.callCount()).isEqualTo(1);
  }
}
