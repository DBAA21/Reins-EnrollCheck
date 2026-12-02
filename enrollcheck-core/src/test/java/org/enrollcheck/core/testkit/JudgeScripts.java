package org.enrollcheck.core.testkit;

import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.ToolDef;
import org.enrollcheck.core.util.Json;

/** Ready-made fake Judge answers (submit_verdicts). */
public final class JudgeScripts {

  private JudgeScripts() {}

  /** The finding ids the Judge's submit_verdicts tool offers in this request (those that passed the pre-check). */
  public static List<String> offeredIds(LlmRequest request) {
    List<String> out = new ArrayList<>();
    for (ToolDef t : request.tools()) {
      if (t.name().equals("submit_verdicts")) {
        t.inputSchema().at("/properties/verdicts/items/properties/findingId/enum").forEach(n -> out.add(n.asText()));
      }
    }
    return out;
  }

  /** One submit_verdicts call; {@code verdicts} maps findingId to VERIFIED or REJECTED. */
  public static LlmResponse verdicts(Map<String, String> verdicts) {
    ArrayNode list = Json.mapper().createArrayNode();
    verdicts.forEach((id, v) -> list.addObject().put("findingId", id).put("verdict", v)
        .put("reason", v.equals("VERIFIED") ? "the page shows it" : "the page does not show it"));
    JsonNode input = Json.mapper().createObjectNode().set("verdicts", list);
    return FakeLlmClient.tools(toolUse("submit_verdicts", input.toString()));
  }

  /** Answers a Judge request with {@code decide(findingId)} for every offered id. */
  public static LlmResponse answer(LlmRequest request, Function<String, String> decide) {
    Map<String, String> v = new LinkedHashMap<>();
    offeredIds(request).forEach(id -> v.put(id, decide.apply(id)));
    return verdicts(v);
  }

  public static LlmResponse verifyAll(LlmRequest request) {
    return answer(request, id -> "VERIFIED");
  }
}
