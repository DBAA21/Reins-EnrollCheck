package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * LM-04: the contract every provider adapter passes, against a local stub server speaking that provider's wire
 * format. Each subclass supplies only the wire details; the scenarios are the same.
 */
abstract class LlmClientContract {

  static final String KEY = "sk-contract-" + java.util.UUID.randomUUID();

  /** One recorded call: its path, headers and JSON body. */
  record Call(String path, Map<String, List<String>> headers, JsonNode body) {}

  HttpServer server;
  final List<Call> calls = new CopyOnWriteArrayList<>();
  volatile int status = 200;
  volatile String reply = "{}";
  volatile String location;

  // ---- the wire format, per provider

  abstract String provider();

  /** The base URL to configure, given the stub's address. */
  abstract String baseUrl(String root);

  abstract LlmClient client(ModelConnection connection, String apiKey);

  abstract String textReply(String text);

  abstract String toolReply(String id, String name, String inputJson);

  abstract String errorReply(String message);

  /** Whether this call carried the key in the provider's header. */
  abstract boolean carriesKey(Call call);

  abstract String systemText(JsonNode body);

  abstract List<String> toolNames(JsonNode body);

  abstract List<String> toolResultIds(JsonNode body);

  @BeforeEach
  void startServer() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      byte[] in = exchange.getRequestBody().readAllBytes();
      calls.add(new Call(exchange.getRequestURI().getPath(), exchange.getRequestHeaders(),
          Json.mapper().readTree(new String(in, StandardCharsets.UTF_8))));
      byte[] out = reply.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      if (location != null && !exchange.getRequestURI().getPath().startsWith("/elsewhere")) {
        exchange.getResponseHeaders().add("Location", location);
      }
      exchange.sendResponseHeaders(status, out.length);
      exchange.getResponseBody().write(out);
      exchange.close();
    });
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  ModelConnection connection(Set<String> acceptedSampling, Map<String, Double> sampling) {
    return new ModelConnection(provider(), "contract-model", null, sampling,
        new ModelConnection.Capabilities(true, true, acceptedSampling),
        baseUrl("http://127.0.0.1:" + server.getAddress().getPort()));
  }

  LlmClient client() {
    return client(connection(Set.of(), Map.of()), KEY);
  }

  static LlmRequest request(List<ToolDef> tools, LlmMessage... messages) {
    return new LlmRequest(Purpose.REVIEWER_PROPOSE, "You review packets.", List.of(messages), tools, 512);
  }

  static final ToolDef TOOL = new ToolDef("submit", "Submits findings.", schema());

  private static JsonNode schema() {
    try {
      return Json.mapper().readTree("{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"integer\"}},"
          + "\"required\":[\"n\"]}");
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  static LlmResponse await(LlmClient client, LlmRequest request) throws Exception {
    return client.complete(request).toCompletableFuture().get(10, TimeUnit.SECONDS);
  }

  static LlmCallException failure(LlmClient client, LlmRequest request) throws Exception {
    try {
      client.complete(request).toCompletableFuture().get(10, TimeUnit.SECONDS);
    } catch (java.util.concurrent.ExecutionException e) {
      Throwable t = e.getCause() instanceof CompletionException ce ? ce.getCause() : e.getCause();
      assertThat(t).isInstanceOf(LlmCallException.class);
      return (LlmCallException) t;
    }
    throw new AssertionError("the call should have failed");
  }

  // ---- the contract

  @Test
  void aTextReplyComesBackAsTextWithUsage() throws Exception {
    reply = textReply("All documents are present.");
    var r = await(client(), request(List.of(), LlmMessage.User.text("Check this packet.")));
    assertThat(r.content()).containsExactly(new ContentBlock.Text("All documents are present."));
    assertThat(r.stopReason()).isEqualTo(StopReason.END_TURN);
    assertThat(r.inputTokens()).isEqualTo(11);
    assertThat(r.outputTokens()).isEqualTo(7);
    assertThat(calls).singleElement().satisfies(c -> {
      assertThat(carriesKey(c)).as("the key travels in the provider's header").isTrue();
      assertThat(systemText(c.body())).isEqualTo("You review packets.");
      assertThat(c.body().path("model").asText()).isEqualTo("contract-model");
    });
  }

  @Test
  void aToolCallComesBackWithItsParsedInputAndTheToolsWereSent() throws Exception {
    reply = toolReply("call_1", "submit", "{\"n\":3}");
    var r = await(client(), request(List.of(TOOL), LlmMessage.User.text("Go.")));
    assertThat(r.stopReason()).isEqualTo(StopReason.TOOL_USE);
    assertThat(r.toolUses()).singleElement().satisfies(t -> {
      assertThat(t.id()).isEqualTo("call_1");
      assertThat(t.name()).isEqualTo("submit");
      assertThat(t.input().path("n").asInt()).isEqualTo(3);
    });
    assertThat(toolNames(calls.get(0).body())).containsExactly("submit");
  }

  @Test
  void aToolLoopSendsTheAssistantTurnAndTheToolResultBack() throws Exception {
    var client = client();
    reply = toolReply("call_7", "submit", "{\"n\":1}");
    var first = await(client, request(List.of(TOOL), LlmMessage.User.text("Go.")));
    reply = textReply("Done.");
    await(client, request(List.of(TOOL), LlmMessage.User.text("Go."), first.asAssistantTurn(),
        new LlmMessage.User(null, List.of(new ToolResult("call_7", "{\"ok\":true}", false)))));
    assertThat(toolResultIds(calls.get(1).body())).containsExactly("call_7");
  }

  @Test
  void samplingIsSentOnlyWhenTheModelAcceptsIt() throws Exception {
    reply = textReply("ok");
    await(client(connection(Set.of(), Map.of("temperature", 0.2)), KEY),
        request(List.of(), LlmMessage.User.text("x")));
    await(client(connection(Set.of("temperature"), Map.of("temperature", 0.2)), KEY),
        request(List.of(), LlmMessage.User.text("x")));
    assertThat(calls.get(0).body().has("temperature")).as("LM-05: never sent to a model that rejects it").isFalse();
    assertThat(calls.get(1).body().path("temperature").asDouble()).isEqualTo(0.2);
  }

  @Test
  void errorsAreClassifiedForTheRetryPolicy() throws Exception {
    status = 429;
    reply = errorReply("slow down");
    assertThat(failure(client(), request(List.of(), LlmMessage.User.text("x"))).kind())
        .isEqualTo(LlmCallException.Kind.RATE_LIMIT);
    status = 500;
    reply = errorReply("boom");
    assertThat(failure(client(), request(List.of(), LlmMessage.User.text("x"))).kind())
        .isEqualTo(LlmCallException.Kind.SERVER);
    status = 400;
    reply = errorReply("bad request");
    assertThat(failure(client(), request(List.of(), LlmMessage.User.text("x"))).kind())
        .isEqualTo(LlmCallException.Kind.INVALID_REQUEST);
  }

  /**
   * LM-08: a redirect is never followed, so a server that passed the address check can't send the request (and the
   * key) on to another address.
   */
  /** Whether an organization chooses this adapter's address (only then can a redirect get around LM-08). */
  boolean organizationChoosesTheAddress() {
    return true;
  }

  @Test
  void aRedirectIsNotFollowed() throws Exception {
    org.junit.jupiter.api.Assumptions.assumeTrue(organizationChoosesTheAddress(),
        "this adapter's address is fixed for organization connections");
    status = 307;
    reply = "{}";
    location = "http://127.0.0.1:" + server.getAddress().getPort() + "/elsewhere/v1/messages";
    failure(client(), request(List.of(), LlmMessage.User.text("x")));
    assertThat(calls).as("only the first request was sent").hasSize(1)
        .allSatisfy(c -> assertThat(c.path()).doesNotStartWith("/elsewhere"));
  }

  /** LM-07: even a server that echoes the key back never puts it in an error the app could log. */
  @Test
  void theKeyNeverAppearsInAnError() throws Exception {
    status = 401;
    reply = errorReply("invalid key " + KEY);
    var e = failure(client(), request(List.of(), LlmMessage.User.text("x")));
    assertThat(e.getMessage()).doesNotContain(KEY);
    // A long body that would be cut in the middle of the key leaves no part of it either.
    reply = errorReply("x".repeat(270) + " " + KEY);
    e = failure(client(), request(List.of(), LlmMessage.User.text("x")));
    assertThat(e.getMessage()).doesNotContain(KEY.substring(0, 12));
  }

  static Duration timeout() {
    return Duration.ofSeconds(10);
  }
}
