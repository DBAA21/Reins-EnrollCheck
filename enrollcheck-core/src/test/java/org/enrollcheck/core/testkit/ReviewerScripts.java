package org.enrollcheck.core.testkit;

import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import java.util.stream.Collectors;
import org.enrollcheck.core.llm.LlmMessage;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.api.model.Packet;

/** Ready-made fake Reviewer behaviour for the fake-permit domain. */
public final class ReviewerScripts {

  private ReviewerScripts() {}

  /** Records every document of the packet in one response, with no field values. */
  public static LlmResponse recordAll(Packet packet) {
    return FakeLlmClient.tools(packet.documents().stream()
        .map(d -> toolUse("record_document_fields",
            "{\"documentId\":\"" + d.documentId() + "\",\"documentType\":\"" + d.declaredType() + "\","
                + "\"fields\":[{\"name\":\"holderName\",\"value\":null,\"page\":null,\"quote\":null}]}"))
        .toArray(org.enrollcheck.core.llm.ContentBlock.ToolUse[]::new));
  }

  public static LlmResponse search(String query) {
    return FakeLlmClient.tools(toolUse("search_regulations", "{\"query\":\"" + query + "\",\"k\":3}"));
  }

  /** Submits one INCONSISTENT finding about FP-03, quoting page 1 of the given document. */
  public static LlmResponse submitOneInconsistency(String documentId, String quote) {
    return FakeLlmClient.tools(toolUse("submit_findings", """
        {"summary":"one issue","findings":[{"type":"INCONSISTENT","requirementId":"FP-03",
          "summary":"The documents disagree.","description":"The holder name differs between the form and the signature",
          "evidence":[{"documentId":"%s","page":1,"quote":"%s"}],
          "citations":["permit-rules#section-3-requests"]}]}""".formatted(documentId, quote)));
  }

  public static LlmResponse submitNothing() {
    return FakeLlmClient.tools(toolUse("submit_findings", "{\"summary\":\"nothing\",\"findings\":[]}"));
  }

  /**
   * A full happy path: extraction records every document; the proposal searches once, then submits
   * one inconsistency on the first document.
   */
  public static FakeLlmClient happyPath(Packet packet) {
    return happyPath(packet, req -> {
      throw new IllegalStateException("no Judge scripted");
    });
  }

  /** {@link #happyPath(Packet)}, with {@code judge} answering every JUDGE request. */
  public static FakeLlmClient happyPath(Packet packet, java.util.function.Function<LlmRequest, LlmResponse> judge) {
    String firstDoc = packet.documents().get(0).documentId();
    String quote = packet.documents().get(0).pages().get(0).text().lines().findFirst().orElse("x");
    return new FakeLlmClient().otherwise(req -> {
      if (req.purpose() == Purpose.JUDGE) {
        return judge.apply(req);
      }
      if (req.purpose() == Purpose.REVIEWER_EXTRACT) {
        return recordAll(packet);
      }
      if (req.purpose() == Purpose.REVIEWER_REVISE) {
        return withdrawAll(req);
      }
      return req.messages().size() == 1 ? search("signed request form") : submitOneInconsistency(firstDoc, quote);
    });
  }

  /** A Reviewer that agrees with the Judge: withdraws every rejected finding the revise request offers (FR-14). */
  public static LlmResponse withdrawAll(LlmRequest req) {
    var revisions = org.enrollcheck.core.util.Json.mapper().createArrayNode();
    req.tools().stream().filter(t -> t.name().equals("submit_revisions")).findFirst().orElseThrow()
        .inputSchema().at("/properties/revisions/items/properties/findingId/enum")
        .forEach(id -> revisions.addObject().put("findingId", id.asText()).put("decision", "withdraw"));
    return FakeLlmClient.tools(toolUse("submit_revisions",
        org.enrollcheck.core.util.Json.mapper().createObjectNode().set("revisions", revisions).toString()));
  }

  /** The text of every tool result the request carries, joined. For assertions. */
  public static String toolResultsText(LlmRequest req) {
    return req.messages().stream()
        .filter(LlmMessage.User.class::isInstance)
        .map(LlmMessage.User.class::cast)
        .flatMap(u -> u.toolResults().stream())
        .map(r -> (r.isError() ? "ERROR " : "") + r.content())
        .collect(Collectors.joining("\n"));
  }
}
