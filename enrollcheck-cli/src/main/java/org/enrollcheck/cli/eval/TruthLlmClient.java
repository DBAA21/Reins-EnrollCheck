package org.enrollcheck.cli.eval;

import org.enrollcheck.core.llm.OfflineLlmClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.enrollcheck.core.llm.ContentBlock;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmMessage;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.StopReason;
import org.enrollcheck.core.llm.ToolDef;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Page;
import org.enrollcheck.core.util.Json;

/**
 * An offline stand-in for Claude, for eval only: it extracts every field exactly as the packet's
 * truth.json says (value, page, verbatim quote) and submits no findings of its own. Running config 2
 * with it measures the rules and the labels with perfect extraction, for free. It never reads
 * expected.json. Config 1 with it reports nothing, since it proposes no findings. As the Judge it
 * verifies every finding it is shown, so config 3 with it measures the rules plus the code pre-check.
 */
public final class TruthLlmClient implements LlmClient {

  public static final String MODEL = "offline-truth";
  private static final Pattern PACKET = Pattern.compile("Packet (\\S+), as of ");

  private final Map<String, TestSet.Item> items;
  /** truth.json per packet, read once here: complete() runs on the Reviewer's thread and must not block. */
  private final Map<String, JsonNode> truths;
  private final AtomicInteger ids = new AtomicInteger();

  public TruthLlmClient(Map<String, TestSet.Item> itemsByPacketId) {
    this.items = Map.copyOf(itemsByPacketId);
    Map<String, JsonNode> t = new java.util.HashMap<>();
    items.forEach((id, item) -> t.put(id, truth(item)));
    this.truths = Map.copyOf(t);
  }

  @Override
  public String model() {
    return MODEL;
  }

  /** NFR-07: recorded in eval output; nothing is sent to a provider. */
  @Override
  public String provider() {
    return "offline";
  }

  @Override
  public CompletionStage<LlmResponse> complete(LlmRequest request) {
    List<ContentBlock> calls = new ArrayList<>();
    for (ToolDef tool : request.tools()) {
      if (tool.name().equals("record_document_fields")) {
        TestSet.Item item = item(request);
        JsonNode truth = truths.get(item.packet().packetId());
        for (JsonNode id : tool.inputSchema().at("/properties/documentId/enum")) {
          calls.add(use(tool.name(), record(item, truth, id.asText())));
        }
      } else if (tool.name().equals("check_requirement")) {
        // FR-11: run every offered requirement's checks before submitting (tool calls are handled in order).
        for (JsonNode id : tool.inputSchema().at("/properties/requirementId/enum")) {
          calls.add(use(tool.name(), Json.mapper().createObjectNode().put("requirementId", id.asText())));
        }
      } else if (tool.name().equals("submit_findings")) {
        calls.add(use(tool.name(), Json.mapper().createObjectNode().put("summary", "offline truth client: no findings")
            .set("findings", Json.mapper().createArrayNode())));
      } else if (tool.name().equals("submit_verdicts")) {
        calls.add(use(tool.name(),
            org.enrollcheck.core.llm.OfflineLlmClient.verifyAll(tool, "offline truth judge: passed the code pre-check")));
      }
    }
    if (calls.isEmpty()) {
      return CompletableFuture.completedFuture(
          new LlmResponse(List.of(new ContentBlock.Text("nothing to do")), StopReason.END_TURN, MODEL, 0, 0, 0, null));
    }
    return CompletableFuture.completedFuture(new LlmResponse(calls, StopReason.TOOL_USE, MODEL, 0, 0, 0, null));
  }

  private TestSet.Item item(LlmRequest request) {
    for (LlmMessage m : request.messages()) {
      if (m instanceof LlmMessage.User u && u.text() != null) {
        Matcher matcher = PACKET.matcher(u.text());
        if (matcher.find() && items.containsKey(matcher.group(1))) {
          return items.get(matcher.group(1));
        }
      }
    }
    throw new IllegalStateException("truth client: the request names no packet of this test set");
  }

  private static JsonNode truth(TestSet.Item item) {
    try {
      return Json.mapper().readTree(item.dir().resolve("truth.json").toFile());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static ObjectNode record(TestSet.Item item, JsonNode truth, String documentId) {
    ObjectNode in = Json.mapper().createObjectNode().put("documentId", documentId);
    ArrayNode fields = Json.mapper().createArrayNode();
    JsonNode doc = truth.get(documentId);
    in.put("documentType", doc == null ? "unknown" : doc.get("documentType").asText());
    Document d = item.packet().document(documentId).orElseThrow();
    if (doc != null) {
      doc.get("fields").fields().forEachRemaining(f -> {
        ObjectNode field = fields.addObject().put("name", f.getKey());
        if (f.getValue().isNull()) {
          field.putNull("value").putNull("page").putNull("quote");
        } else {
          String v = f.getValue().asText();
          field.put("value", v).put("page", page(d, v)).put("quote", v);
        }
      });
    }
    in.set("fields", fields);
    return in;
  }

  private static int page(Document d, String quote) {
    for (Page p : d.pages()) {
      if (p.text().contains(quote)) {
        return p.number();
      }
    }
    return 1;
  }

  private ContentBlock.ToolUse use(String name, JsonNode input) {
    return new ContentBlock.ToolUse("truth_" + ids.incrementAndGet(), name, input);
  }
}
