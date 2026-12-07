package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;

/** LM-04: the OpenAI-compatible adapter passes the provider contract (chat completions wire format). */
class OpenAiCompatibleContractTest extends LlmClientContract {

  @Override
  String provider() {
    return ModelConnection.OPENAI_COMPATIBLE;
  }

  @Override
  String baseUrl(String root) {
    return root + "/v1";
  }

  @Override
  LlmClient client(ModelConnection connection, String apiKey) {
    // The client the app uses for organization connections (no redirects).
    return LlmClients.create(connection, apiKey, timeout());
  }

  private static String usage() {
    return "\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":7}";
  }

  @Override
  String textReply(String text) {
    return "{\"model\":\"contract-model\",\"choices\":[{\"index\":0,\"finish_reason\":\"stop\",\"message\":"
        + "{\"role\":\"assistant\",\"content\":\"" + text + "\"}}]," + usage() + "}";
  }

  @Override
  String toolReply(String id, String name, String inputJson) {
    return "{\"model\":\"contract-model\",\"choices\":[{\"index\":0,\"finish_reason\":\"tool_calls\",\"message\":"
        + "{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"" + id + "\",\"type\":\"function\","
        + "\"function\":{\"name\":\"" + name + "\",\"arguments\":" + org.enrollcheck.core.util.Json.mapper()
            .valueToTree(inputJson).toString() + "}}]}}]," + usage() + "}";
  }

  @Override
  String errorReply(String message) {
    return "{\"error\":{\"message\":\"" + message + "\",\"type\":\"invalid_request_error\"}}";
  }

  @Override
  boolean carriesKey(Call call) {
    return call.path().equals("/v1/chat/completions")
        && List.of("Bearer " + KEY).equals(call.headers().get("Authorization"));
  }

  @Override
  String systemText(JsonNode body) {
    JsonNode first = body.path("messages").path(0);
    return first.path("role").asText().equals("system") ? first.path("content").asText() : null;
  }

  @Override
  List<String> toolNames(JsonNode body) {
    List<String> out = new ArrayList<>();
    body.path("tools").forEach(t -> out.add(t.path("function").path("name").asText()));
    return out;
  }

  @Override
  List<String> toolResultIds(JsonNode body) {
    List<String> out = new ArrayList<>();
    body.path("messages").forEach(m -> {
      if (m.path("role").asText().equals("tool")) {
        out.add(m.path("tool_call_id").asText());
      }
    });
    return out;
  }
}
