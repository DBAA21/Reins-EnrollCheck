package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.enrollcheck.core.util.Json;

/**
 * LM-06 "Test connection": before an organization's connection can be saved, the model must make one tool call
 * whose input matches a JSON schema (a review depends on both). A third, informational probe checks whether it
 * accepts a sampling setting; organization connections send none either way. Blocks for at most about three times
 * {@code timeout}: call it from a web thread, never an actor.
 */
public final class ConnectionCheck {

  /** What the test found; {@code ok} only with tool calling and schema-valid output. */
  public record Result(boolean ok, ModelConnection.Capabilities capabilities, List<String> problems) {
    public Result {
      problems = List.copyOf(problems);
    }

    static Result failed(String problem) {
      return new Result(false, new ModelConnection.Capabilities(false, false, Set.of()), List.of(problem));
    }
  }

  static final String TOOL = "record_check";
  static final JsonNode SCHEMA = parse("""
      {"type": "object",
       "properties": {"answer": {"type": "string", "enum": ["ok"]}, "number": {"type": "integer"}},
       "required": ["answer", "number"], "additionalProperties": false}
      """);
  static final String NO_TOOL_CALL = "The model did not call a tool. EnrollCheck needs a model with tool calling.";
  static final String BAD_JSON = "The model's tool input did not match the JSON schema. EnrollCheck needs "
      + "schema-valid JSON output.";

  private ConnectionCheck() {}

  private static JsonNode parse(String json) {
    try {
      return Json.mapper().readTree(json);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  /**
   * @param clients builds the client for a connection (the factory a review would use)
   */
  public static Result run(ModelConnection connection, Function<ModelConnection, LlmClient> clients,
      Duration timeout) {
    LlmResponse reply;
    LlmClient client = null;
    try {
      client = clients.apply(connection);
      reply = call(client, timeout);
    } catch (RuntimeException e) {
      return Result.failed("The model could not be reached: " + reason(e));
    } finally {
      if (client != null) {
        client.close();
      }
    }
    var call = reply.toolUses().stream().filter(t -> t.name().equals(TOOL)).findFirst();
    boolean tools = call.isPresent();
    boolean json = tools && SchemaValidator.validate(SCHEMA, call.get().input()).isEmpty();
    List<String> problems = new ArrayList<>();
    if (!tools) {
      problems.add(NO_TOOL_CALL);
    } else if (!json) {
      problems.add(BAD_JSON);
    }
    return new Result(problems.isEmpty(),
        new ModelConnection.Capabilities(tools, json, tools && acceptsSampling(connection, clients, timeout)
            ? Set.of("temperature") : Set.of()),
        problems);
  }

  private static LlmResponse call(LlmClient client, Duration timeout) {
    var request = new LlmRequest(Purpose.BASELINE,
        "This is a connection test. Call the " + TOOL + " tool once with answer \"ok\" and number 7. Do not "
            + "write anything else.",
        List.of(LlmMessage.User.text("Run the connection test.")),
        List.of(new ToolDef(TOOL, "Records the result of a connection test.", SCHEMA)), 256);
    try {
      return client.complete(request).toCompletableFuture().get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted", e);
    } catch (java.util.concurrent.TimeoutException e) {
      throw new IllegalStateException("no answer within " + timeout.toSeconds() + " s", e);
    } catch (java.util.concurrent.ExecutionException e) {
      throw e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
    }
  }

  /** The same request with temperature 0 sent; a model that rejects sampling settings refuses it. */
  private static boolean acceptsSampling(ModelConnection connection, Function<ModelConnection, LlmClient> clients,
      Duration timeout) {
    var withSampling = new ModelConnection(connection.provider(), connection.modelId(), connection.effort(),
        Map.of("temperature", 0.0), new ModelConnection.Capabilities(true, true, Set.of("temperature")),
        connection.baseUrl());
    LlmClient client = null;
    try {
      client = clients.apply(withSampling);
      call(client, timeout);
      return true;
    } catch (RuntimeException e) {
      return false;
    } finally {
      if (client != null) {
        client.close();
      }
    }
  }

  private static String reason(RuntimeException e) {
    String m = e.getMessage();
    return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
  }
}
