package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.util.Json;

/**
 * A deterministic stand-in for Claude, for {@code --llm fake} in the CLI and the web app: no network, no key, no cost.
 * It records every document with no field values and submits no findings, so the report shows exactly
 * what the deterministic rules found. As the Judge it verifies every finding it is shown: those are the
 * ones that already passed the code pre-check (FR-12), so config 3 with it measures the pre-check only.
 */
public final class OfflineLlmClient implements LlmClient {

  public static final String MODEL = "offline-fake";
  static final String SUBMIT_VERDICTS = "submit_verdicts";

  /** A submit_verdicts input that verifies every finding id the tool offers. */
  public static JsonNode verifyAll(ToolDef tool, String reason) {
    var verdicts = Json.mapper().createArrayNode();
    for (JsonNode id : tool.inputSchema().at("/properties/verdicts/items/properties/findingId/enum")) {
      verdicts.addObject().put("findingId", id.asText()).put("verdict", "VERIFIED").put("reason", reason);
    }
    return Json.mapper().createObjectNode().set("verdicts", verdicts);
  }
  private final AtomicInteger ids = new AtomicInteger();

  @Override
  public String model() {
    return MODEL;
  }

  @Override
  public String provider() {
    return "offline";
  }

  @Override
  public CompletionStage<LlmResponse> complete(LlmRequest request) {
    List<ContentBlock> calls = new ArrayList<>();
    for (ToolDef tool : request.tools()) {
      if (tool.name().equals("record_document_fields")) {
        for (JsonNode id : tool.inputSchema().at("/properties/documentId/enum")) {
          calls.add(use(tool.name(), Json.mapper().createObjectNode()
              .put("documentId", id.asText()).put("documentType", "unknown").set("fields", Json.mapper().createArrayNode())));
        }
      } else if (tool.name().equals("check_requirement")) {
        // FR-11: run every offered requirement's checks before submitting (tool calls are handled in order).
        for (JsonNode id : tool.inputSchema().at("/properties/requirementId/enum")) {
          calls.add(use(tool.name(), Json.mapper().createObjectNode().put("requirementId", id.asText())));
        }
      } else if (tool.name().equals("submit_findings")) {
        calls.add(use(tool.name(), Json.mapper().createObjectNode()
            .put("summary", "offline fake: no LLM findings").set("findings", Json.mapper().createArrayNode())));
      } else if (tool.name().equals(SUBMIT_VERDICTS)) {
        calls.add(use(tool.name(), verifyAll(tool, "offline fake judge: passed the code pre-check")));
      }
    }
    var stop = calls.isEmpty() ? StopReason.END_TURN : StopReason.TOOL_USE;
    if (calls.isEmpty()) {
      calls.add(new ContentBlock.Text("offline fake: nothing to do"));
    }
    return CompletableFuture.completedFuture(new LlmResponse(calls, stop, MODEL, 0, 0, 0, null));
  }

  private ContentBlock.ToolUse use(String name, JsonNode input) {
    return new ContentBlock.ToolUse("offline_" + ids.incrementAndGet(), name, input);
  }
}
