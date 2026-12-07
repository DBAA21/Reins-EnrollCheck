package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;

/** LM-04: the Anthropic adapter passes the same provider contract (Messages API wire format). */
class AnthropicContractTest extends LlmClientContract {

  @Override
  String provider() {
    return ModelConnection.ANTHROPIC;
  }

  /** The SDK follows redirects, so organization connections may not choose its address (see the test below). */
  @Override
  boolean organizationChoosesTheAddress() {
    return false;
  }

  /** LM-08: an organization's Anthropic connection can't name a base URL at all. */
  @org.junit.jupiter.api.Test
  void anOrganizationAnthropicConnectionCannotNameABaseUrl() {
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> LlmClients.create(connection(java.util.Set.of(), java.util.Map.of()), KEY, timeout()))
        .isInstanceOf(IllegalStateException.class).hasMessage(LlmClients.ANTHROPIC_NO_BASE_URL);
  }

  @Override
  String baseUrl(String root) {
    return root;
  }

  @Override
  LlmClient client(ModelConnection connection, String apiKey) {
    return AnthropicLlmClient.withKey(connection, apiKey, timeout());
  }

  private static String usage() {
    return "\"usage\":{\"input_tokens\":11,\"output_tokens\":7}";
  }

  @Override
  String textReply(String text) {
    return "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"contract-model\","
        + "\"content\":[{\"type\":\"text\",\"text\":\"" + text + "\"}],\"stop_reason\":\"end_turn\","
        + "\"stop_sequence\":null," + usage() + "}";
  }

  @Override
  String toolReply(String id, String name, String inputJson) {
    return "{\"id\":\"msg_2\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"contract-model\","
        + "\"content\":[{\"type\":\"tool_use\",\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"input\":"
        + inputJson + "}],\"stop_reason\":\"tool_use\",\"stop_sequence\":null," + usage() + "}";
  }

  @Override
  String errorReply(String message) {
    return "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"" + message + "\"}}";
  }

  @Override
  boolean carriesKey(Call call) {
    // The SDK sends the key as X-Api-Key or as a bearer token, depending on its version.
    return call.path().equals("/v1/messages") && (List.of(KEY).equals(call.headers().get("X-api-key"))
        || List.of("Bearer " + KEY).equals(call.headers().get("Authorization")));
  }

  @Override
  String systemText(JsonNode body) {
    JsonNode s = body.path("system");
    return s.isTextual() ? s.asText() : s.path(0).path("text").asText(null);
  }

  @Override
  List<String> toolNames(JsonNode body) {
    List<String> out = new ArrayList<>();
    body.path("tools").forEach(t -> out.add(t.path("name").asText()));
    return out;
  }

  @Override
  List<String> toolResultIds(JsonNode body) {
    List<String> out = new ArrayList<>();
    body.path("messages").forEach(m -> m.path("content").forEach(c -> {
      if (c.path("type").asText().equals("tool_result")) {
        out.add(c.path("tool_use_id").asText());
      }
    }));
    return out;
  }
}
