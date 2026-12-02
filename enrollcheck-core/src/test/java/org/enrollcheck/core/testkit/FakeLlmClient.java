package org.enrollcheck.core.testkit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.enrollcheck.core.llm.ContentBlock;
import org.enrollcheck.core.llm.LlmCallException;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.StopReason;
import org.enrollcheck.core.util.Json;

/**
 * A scripted LlmClient for unit tests. It never touches the network. Scripted steps are used first,
 * in order; after that the fallback responder answers (if set), otherwise the call fails. Every
 * request is recorded so tests can count calls (FR-20).
 */
public final class FakeLlmClient implements LlmClient {

  public static final String MODEL = "fake-model";

  @FunctionalInterface
  public interface Step {
    CompletionStage<LlmResponse> apply(LlmRequest request);
  }

  private final Deque<Step> script = new ArrayDeque<>();
  private final List<LlmRequest> requests = new ArrayList<>();
  private Function<LlmRequest, LlmResponse> fallback;
  private static final AtomicInteger IDS = new AtomicInteger();

  public synchronized FakeLlmClient then(Step step) {
    script.addLast(step);
    return this;
  }

  public FakeLlmClient thenRespond(LlmResponse response) {
    return then(r -> CompletableFuture.completedFuture(response));
  }

  public FakeLlmClient thenFail(LlmCallException.Kind kind) {
    return then(r -> CompletableFuture.failedFuture(new LlmCallException(kind, "scripted failure")));
  }

  public FakeLlmClient failTimes(int n, LlmCallException.Kind kind) {
    for (int i = 0; i < n; i++) {
      thenFail(kind);
    }
    return this;
  }

  /** Answers every call not covered by the script. */
  public synchronized FakeLlmClient otherwise(Function<LlmRequest, LlmResponse> responder) {
    this.fallback = responder;
    return this;
  }

  /** A step that never completes: for ask-timeout tests. */
  public FakeLlmClient thenHang() {
    return then(r -> new CompletableFuture<>());
  }

  @Override
  public synchronized CompletionStage<LlmResponse> complete(LlmRequest request) {
    requests.add(request);
    Step step = script.pollFirst();
    if (step != null) {
      return step.apply(request);
    }
    if (fallback != null) {
      try {
        return CompletableFuture.completedFuture(fallback.apply(request));
      } catch (RuntimeException e) {
        return CompletableFuture.failedFuture(e);
      }
    }
    return CompletableFuture.failedFuture(
        new LlmCallException(LlmCallException.Kind.OTHER, "FakeLlmClient script exhausted at call " + requests.size()));
  }

  @Override
  public String model() {
    return MODEL;
  }

  public synchronized int callCount() {
    return requests.size();
  }

  public synchronized List<LlmRequest> requests() {
    return List.copyOf(requests);
  }

  // ---- response builders -------------------------------------------------------------------

  public static LlmResponse response(StopReason stop, ContentBlock... blocks) {
    return new LlmResponse(List.of(blocks), stop, MODEL, 100, 50, 0, null);
  }

  /** A response that calls the given tools, in order. */
  public static LlmResponse tools(ContentBlock.ToolUse... uses) {
    return response(StopReason.TOOL_USE, uses);
  }

  public static LlmResponse endTurn(String text) {
    return response(StopReason.END_TURN, new ContentBlock.Text(text));
  }

  public static ContentBlock.ToolUse toolUse(String name, String jsonInput) {
    try {
      JsonNode input = Json.mapper().readTree(jsonInput);
      return new ContentBlock.ToolUse("toolu_" + IDS.incrementAndGet(), name, input);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("bad JSON in test: " + jsonInput, e);
    }
  }
}
