package org.enrollcheck.core.llm;

import com.anthropic.client.AnthropicClientAsync;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.GatewayTimeoutException;
import com.anthropic.errors.InternalServerException;
import com.anthropic.errors.OverloadedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.RequestTimeoutException;
import com.anthropic.errors.ServiceUnavailableException;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/**
 * The real Claude client, on the official Anthropic Java SDK's async client (D4). The API key comes
 * only from the ANTHROPIC_API_KEY environment variable. The SDK's own retries are turned off, so
 * {@link RetryingLlmClient} is the single retry policy (NFR-04). The model id and settings come from a
 * {@link ModelConnection} (D18): nothing is pinned, and a sampling setting is sent only when the connection says the
 * model accepts it (LM-05).
 *
 * <p>Each response is kept as the SDK's own {@link MessageParam}, so the assistant turn, thinking
 * blocks included, goes back to the API unchanged during a tool loop.
 */
public final class AnthropicLlmClient implements LlmClient {

  private final AnthropicClientAsync client;
  private final ModelConnection connection;
  /** An organization's key, scrubbed from error messages (LM-07); null for the platform's environment key. */
  private final String apiKey;

  public AnthropicLlmClient(AnthropicClientAsync client, ModelConnection connection) {
    this(client, connection, null);
  }

  private AnthropicLlmClient(AnthropicClientAsync client, ModelConnection connection, String apiKey) {
    if (!"anthropic".equals(connection.provider())) {
      throw new IllegalArgumentException("not an anthropic connection: " + connection.provider());
    }
    this.client = client;
    this.connection = connection;
    this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey;
  }

  /** An organization's own Anthropic connection (LM-03): its key, and its base URL when it names one. */
  static AnthropicLlmClient withKey(ModelConnection connection, String apiKey, Duration timeout) {
    var builder = AnthropicOkHttpClient.builder().apiKey(apiKey == null ? "" : apiKey).maxRetries(0).timeout(timeout);
    if (connection.baseUrl() != null) {
      builder.baseUrl(connection.baseUrl());
    }
    return new AnthropicLlmClient(builder.build().async(), connection, apiKey);
  }

  /** Reads ANTHROPIC_API_KEY (and the other ANTHROPIC_* settings) from the environment. */
  static AnthropicLlmClient fromEnv(ModelConnection connection, Duration timeout) {
    var client = AnthropicOkHttpClient.builder().fromEnv().maxRetries(0).timeout(timeout).build().async();
    return new AnthropicLlmClient(client, connection);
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
  public void close() {
    client.close();
  }

  @Override
  public CompletionStage<LlmResponse> complete(LlmRequest request) {
    MessageCreateParams params;
    try {
      params = toParams(request);
    } catch (RuntimeException e) {
      return CompletableFuture.failedFuture(new LlmCallException(LlmCallException.Kind.INVALID_REQUEST, e.getMessage(), e));
    }
    return client.messages().create(params)
        .handle((message, err) -> {
          if (err != null) {
            throw scrub(classify(err));
          }
          return fromMessage(message);
        });
  }

  // ---- request ------------------------------------------------------------------------------

  /** Package-visible for the LM-05 test: what would be sent, without sending it. */
  MessageCreateParams toParams(LlmRequest request) {
    var b = MessageCreateParams.builder()
        .model(connection.modelId())
        .maxTokens(request.maxTokens())
        .system(request.system());
    if (connection.effort() != null) {
      b.outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.of(connection.effort())).build());
    }
    // LM-05: only the sampling settings the model accepts; a model that rejects them never receives one. This SDK
    // version has no typed sampling fields, so they go in the request body under the API's own names.
    connection.sentSampling().forEach((name, value) -> b.putAdditionalBodyProperty(name,
        name.equals("top_k") ? JsonValue.from(Math.round(value)) : JsonValue.from(value)));
    for (ToolDef t : request.tools()) {
      b.addTool(toTool(t));
    }
    for (LlmMessage m : request.messages()) {
      b.addMessage(toParam(m));
    }
    return b.build();
  }

  private static Tool toTool(ToolDef t) {
    JsonNode schema = t.inputSchema();
    var props = Tool.InputSchema.Properties.builder();
    JsonNode p = schema.get("properties");
    if (p != null) {
      p.fields().forEachRemaining(e -> props.putAdditionalProperty(e.getKey(), JsonValue.fromJsonNode(e.getValue())));
    }
    var input = Tool.InputSchema.builder().properties(props.build());
    JsonNode required = schema.get("required");
    if (required != null) {
      List<String> names = new ArrayList<>();
      required.forEach(n -> names.add(n.asText()));
      input.required(names);
    }
    if (schema.has("additionalProperties")) {
      input.putAdditionalProperty("additionalProperties", JsonValue.fromJsonNode(schema.get("additionalProperties")));
    }
    return Tool.builder().name(t.name()).description(t.description()).inputSchema(input.build()).build();
  }

  private static MessageParam toParam(LlmMessage m) {
    return switch (m) {
      case LlmMessage.User u when u.toolResults().isEmpty() -> MessageParam.ofUser(u.text());
      case LlmMessage.User u -> {
        List<ContentBlockParam> blocks = new ArrayList<>();
        for (ToolResult r : u.toolResults()) {
          blocks.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
              .toolUseId(r.toolUseId()).content(r.content()).isError(r.isError()).build()));
        }
        if (u.text() != null && !u.text().isBlank()) {
          blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text(u.text()).build()));
        }
        yield MessageParam.ofUserOfContentBlockParams(blocks);
      }
      case LlmMessage.Assistant a when a.providerPayload() instanceof MessageParam param -> param;
      case LlmMessage.Assistant a -> throw new IllegalArgumentException(
          "an assistant turn must come from this client's own response to be sent back unchanged");
    };
  }

  // ---- response -----------------------------------------------------------------------------

  private static LlmResponse fromMessage(Message message) {
    List<ContentBlock> content = new ArrayList<>();
    for (var block : message.content()) {
      block.text().ifPresent(t -> content.add(new ContentBlock.Text(t.text())));
      block.toolUse().ifPresent(t -> content.add(
          new ContentBlock.ToolUse(t.id(), t.name(), t._input().convert(JsonNode.class))));
    }
    var usage = message.usage();
    return new LlmResponse(
        content, stopReason(message), message.model().asString(), usage.inputTokens(), usage.outputTokens(),
        usage.cacheReadInputTokens().orElse(0L), message.toParam());
  }

  private static StopReason stopReason(Message message) {
    if (message.stopReason().isEmpty()) {
      return StopReason.OTHER;
    }
    var known = message.stopReason().get().known();
    return switch (known) {
      case END_TURN, STOP_SEQUENCE -> StopReason.END_TURN;
      case TOOL_USE -> StopReason.TOOL_USE;
      case MAX_TOKENS, MODEL_CONTEXT_WINDOW_EXCEEDED -> StopReason.MAX_TOKENS;
      case REFUSAL -> StopReason.REFUSAL;
      default -> StopReason.OTHER;
    };
  }

  /** LM-07: an organization's key never leaves in an error message, whatever the server sent back. */
  private LlmCallException scrub(LlmCallException e) {
    if (apiKey == null || e.getMessage() == null || !e.getMessage().contains(apiKey)) {
      return e;
    }
    String text = e.getMessage().substring(e.kind().name().length() + 2).replace(apiKey, "[key]");
    return new LlmCallException(e.kind(), text);
  }

  static LlmCallException classify(Throwable err) {
    Throwable t = err;
    while (t instanceof CompletionException && t.getCause() != null) {
      t = t.getCause();
    }
    if (t instanceof LlmCallException lce) {
      return lce;
    }
    String msg = String.valueOf(t.getMessage());
    LlmCallException.Kind kind;
    if (t instanceof RateLimitException) {
      kind = LlmCallException.Kind.RATE_LIMIT;
    } else if (t instanceof InternalServerException || t instanceof OverloadedException
        || t instanceof ServiceUnavailableException) {
      kind = LlmCallException.Kind.SERVER;
    } else if (t instanceof RequestTimeoutException || t instanceof GatewayTimeoutException
        || t instanceof AnthropicIoException || t instanceof java.util.concurrent.TimeoutException) {
      kind = LlmCallException.Kind.TIMEOUT;
    } else if (t instanceof AnthropicServiceException se) {
      kind = se.statusCode() >= 500 ? LlmCallException.Kind.SERVER : LlmCallException.Kind.INVALID_REQUEST;
      msg = "HTTP " + se.statusCode() + ": " + msg;
    } else {
      kind = LlmCallException.Kind.OTHER;
    }
    return new LlmCallException(kind, msg, t);
  }

  /** For logging: provider, model and the settings this client actually sends (NFR-07). */
  public Map<String, Object> describe() {
    return connection.sentSettings();
  }
}
