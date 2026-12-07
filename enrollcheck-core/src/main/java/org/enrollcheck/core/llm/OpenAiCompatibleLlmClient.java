package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.util.Json;

/**
 * LM-04 (Should): any server that speaks OpenAI-style chat completions with tool calling, which covers most
 * self-hosted model servers. Plain JDK HTTP, no provider SDK. The key is sent only in the Authorization header and
 * never appears in an error message (LM-07); only the sampling settings the connection accepts are sent (LM-05).
 * Retries belong to {@link RetryingLlmClient}.
 */
public final class OpenAiCompatibleLlmClient implements LlmClient {

  private static final int MAX_ERROR_TEXT = 300;

  private final ModelConnection connection;
  private final String apiKey;
  private final Duration timeout;
  private final HttpClient http;
  private final URI endpoint;

  /**
   * @param apiKey the key, or null for a server that needs none
   */
  public OpenAiCompatibleLlmClient(ModelConnection connection, String apiKey, Duration timeout, HttpClient http) {
    if (!ModelConnection.OPENAI_COMPATIBLE.equals(connection.provider())) {
      throw new IllegalArgumentException("not an OpenAI-compatible connection: " + connection.provider());
    }
    if (connection.baseUrl() == null) {
      throw new IllegalArgumentException("an OpenAI-compatible connection needs a base URL");
    }
    this.connection = connection;
    this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey;
    this.timeout = timeout;
    this.http = http;
    String base = connection.baseUrl().endsWith("/") ? connection.baseUrl() : connection.baseUrl() + "/";
    this.endpoint = URI.create(base).resolve("chat/completions");
  }

  @Override
  public String model() {
    return connection.modelId();
  }

  @Override
  public String provider() {
    return connection.provider();
  }

  @Override
  public CompletionStage<LlmResponse> complete(LlmRequest request) {
    HttpRequest httpRequest;
    try {
      var b = HttpRequest.newBuilder(endpoint).timeout(timeout)
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.mapper().writeValueAsString(body(request))));
      if (apiKey != null) {
        b.header("Authorization", "Bearer " + apiKey);
      }
      httpRequest = b.build();
    } catch (IOException | RuntimeException e) {
      return CompletableFuture.failedFuture(
          new LlmCallException(LlmCallException.Kind.INVALID_REQUEST, scrub(e.getMessage()), e));
    }
    return http.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofString())
        .handle((response, err) -> {
          if (err != null) {
            throw classify(err);
          }
          if (response.statusCode() / 100 != 2) {
            throw httpError(response.statusCode(), response.body());
          }
          return fromBody(response.body());
        });
  }

  // ---- request ------------------------------------------------------------------------------

  /** Package-visible for the contract tests: the JSON body that would be sent. */
  ObjectNode body(LlmRequest request) {
    ObjectNode body = Json.mapper().createObjectNode();
    body.put("model", connection.modelId());
    body.put("max_tokens", request.maxTokens());
    // LM-05: only accepted sampling settings; top_k is not part of the chat completions API.
    connection.sentSampling().forEach((name, value) -> {
      if (!name.equals("top_k")) {
        body.put(name, value);
      }
    });
    ArrayNode messages = body.putArray("messages");
    messages.addObject().put("role", "system").put("content", request.system());
    for (LlmMessage m : request.messages()) {
      switch (m) {
        case LlmMessage.User u -> {
          for (ToolResult r : u.toolResults()) {
            messages.addObject().put("role", "tool").put("tool_call_id", r.toolUseId())
                .put("content", r.isError() ? "ERROR: " + r.content() : r.content());
          }
          if (u.text() != null && !u.text().isBlank()) {
            messages.addObject().put("role", "user").put("content", u.text());
          }
        }
        case LlmMessage.Assistant a -> messages.add(assistantTurn(a));
      }
    }
    if (!request.tools().isEmpty()) {
      ArrayNode tools = body.putArray("tools");
      for (ToolDef t : request.tools()) {
        ObjectNode fn = tools.addObject().put("type", "function").putObject("function");
        fn.put("name", t.name()).put("description", t.description()).set("parameters", t.inputSchema());
      }
    }
    return body;
  }

  /** The assistant message exactly as the server sent it, or rebuilt from its content blocks. */
  private static JsonNode assistantTurn(LlmMessage.Assistant a) {
    if (a.providerPayload() instanceof JsonNode original) {
      return original;
    }
    ObjectNode msg = Json.mapper().createObjectNode().put("role", "assistant");
    StringBuilder text = new StringBuilder();
    ArrayNode calls = Json.mapper().createArrayNode();
    for (ContentBlock c : a.content()) {
      switch (c) {
        case ContentBlock.Text t -> text.append(t.text());
        case ContentBlock.ToolUse tu -> {
          ObjectNode call = calls.addObject().put("id", tu.id()).put("type", "function");
          call.putObject("function").put("name", tu.name()).put("arguments", tu.input().toString());
        }
      }
    }
    msg.put("content", text.toString());
    if (!calls.isEmpty()) {
      msg.set("tool_calls", calls);
    }
    return msg;
  }

  // ---- response -----------------------------------------------------------------------------

  private LlmResponse fromBody(String body) {
    JsonNode root;
    try {
      root = Json.mapper().readTree(body);
    } catch (IOException e) {
      throw new LlmCallException(LlmCallException.Kind.INVALID_OUTPUT, "the response is not JSON", e);
    }
    JsonNode choice = root.path("choices").path(0);
    JsonNode message = choice.path("message");
    if (message.isMissingNode()) {
      throw new LlmCallException(LlmCallException.Kind.INVALID_OUTPUT, "the response has no message");
    }
    List<ContentBlock> content = new ArrayList<>();
    if (message.hasNonNull("content") && !message.get("content").asText().isEmpty()) {
      content.add(new ContentBlock.Text(message.get("content").asText()));
    }
    for (JsonNode call : message.path("tool_calls")) {
      JsonNode fn = call.path("function");
      JsonNode input;
      try {
        input = Json.mapper().readTree(fn.path("arguments").asText("{}"));
      } catch (IOException e) {
        throw new LlmCallException(LlmCallException.Kind.INVALID_OUTPUT,
            "tool call " + fn.path("name").asText() + " has arguments that are not JSON", e);
      }
      content.add(new ContentBlock.ToolUse(call.path("id").asText(), fn.path("name").asText(), input));
    }
    JsonNode usage = root.path("usage");
    return new LlmResponse(content, stopReason(choice.path("finish_reason").asText(""), content),
        root.path("model").asText(connection.modelId()), usage.path("prompt_tokens").asLong(0),
        usage.path("completion_tokens").asLong(0), usage.path("prompt_tokens_details").path("cached_tokens").asLong(0),
        message.deepCopy());
  }

  private static StopReason stopReason(String finish, List<ContentBlock> content) {
    return switch (finish) {
      case "stop" -> content.stream().anyMatch(ContentBlock.ToolUse.class::isInstance)
          ? StopReason.TOOL_USE : StopReason.END_TURN;
      case "tool_calls", "function_call" -> StopReason.TOOL_USE;
      case "length" -> StopReason.MAX_TOKENS;
      case "content_filter" -> StopReason.REFUSAL;
      default -> StopReason.OTHER;
    };
  }

  // ---- errors -------------------------------------------------------------------------------

  private LlmCallException httpError(int status, String body) {
    LlmCallException.Kind kind;
    if (status == 429) {
      kind = LlmCallException.Kind.RATE_LIMIT;
    } else if (status == 408 || status == 504) {
      kind = LlmCallException.Kind.TIMEOUT;
    } else if (status >= 500) {
      kind = LlmCallException.Kind.SERVER;
    } else {
      kind = LlmCallException.Kind.INVALID_REQUEST;
    }
    // Scrub first: cutting first could leave part of the key that no longer matches.
    String text = body == null ? "" : scrub(body.strip());
    if (text.length() > MAX_ERROR_TEXT) {
      text = text.substring(0, MAX_ERROR_TEXT) + "...";
    }
    return new LlmCallException(kind, "HTTP " + status + ": " + text);
  }

  private LlmCallException classify(Throwable err) {
    Throwable t = err;
    while (t instanceof CompletionException && t.getCause() != null) {
      t = t.getCause();
    }
    if (t instanceof LlmCallException lce) {
      return lce;
    }
    LlmCallException.Kind kind = t instanceof HttpTimeoutException || t instanceof IOException
        ? LlmCallException.Kind.TIMEOUT : LlmCallException.Kind.OTHER;
    return new LlmCallException(kind, t.getClass().getSimpleName() + ": " + scrub(String.valueOf(t.getMessage())), t);
  }

  /** LM-07: whatever a server or the network says, the key never leaves in an error message. */
  private String scrub(String text) {
    return apiKey == null || text == null ? text : text.replace(apiKey, "[key]");
  }
}
