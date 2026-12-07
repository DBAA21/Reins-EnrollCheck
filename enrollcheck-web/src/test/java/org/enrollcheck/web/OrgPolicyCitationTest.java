package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;
import org.enrollcheck.core.llm.ContentBlock;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmMessage;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.llm.StopReason;
import org.enrollcheck.core.llm.ToolDef;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * KL-03, UI-14, KL-02, DR-12 through the web API (review finding 5): two organizations upload policies; a scripted
 * model cites them. An organization's own policy is retrieved, cited, verified and shown as its own (positive
 * control); another organization's policy id, or a policy of another checklist of the same organization, is refused
 * exactly like a made-up id; this holds in both directions; and a removed policy is no longer retrieved or citable,
 * while an old report still shows it as the organization's own.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class OrgPolicyCitationTest {

  /** The offline model, except that the Reviewer's first proposal cites {@link #cite} (when set). */
  static final class CitingLlm implements LlmClient {
    final OfflineLlmClient offline = new OfflineLlmClient();
    volatile String cite;
    final List<LlmRequest> requests = Collections.synchronizedList(new ArrayList<>());

    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      requests.add(request);
      if (request.purpose() != Purpose.REVIEWER_PROPOSE || cite == null) {
        return offline.complete(request);
      }
      List<ContentBlock> calls = new ArrayList<>();
      if (request.messages().size() == 1) {
        ToolDef submit = null;
        for (ToolDef t : request.tools()) {
          if (t.name().equals("check_requirement")) {
            for (JsonNode id : t.inputSchema().at("/properties/requirementId/enum")) {
              calls.add(use("check_requirement", "{\"requirementId\":\"" + id.asText() + "\"}"));
            }
          }
          if (t.name().equals("submit_findings")) {
            submit = t;
          }
        }
        String doc = submit.inputSchema()
            .at("/properties/findings/items/properties/evidence/items/properties/documentId/enum/0").asText();
        calls.add(use("submit_findings", """
            {"summary":"one issue","findings":[{"type":"INCONSISTENT","requirementId":"LC-01",
              "summary":"The application doesn't follow the organization's rule.","description":"See the policy.",
              "evidence":[{"documentId":"%s","page":1,"quote":"Applicant name: Riley Sample"}],
              "citations":["%s"]}]}""".formatted(doc, cite)));
      } else {
        calls.add(use("submit_findings", "{\"summary\":\"nothing\",\"findings\":[]}"));
      }
      return CompletableFuture.completedFuture(new LlmResponse(calls, StopReason.TOOL_USE, model(), 10, 10, 0, null));
    }

    private static ContentBlock.ToolUse use(String name, String json) {
      try {
        return new ContentBlock.ToolUse("toolu_" + UUID.randomUUID(), name, Json.mapper().readTree(json));
      } catch (Exception e) {
        throw new IllegalArgumentException(e);
      }
    }

    @Override
    public String model() {
      return "citing-fake";
    }

    @Override
    public String provider() {
      return "offline";
    }

    /** The Reviewer's first proposal prompt of the last review. */
    String proposePrompt() {
      return requests.stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).findFirst()
          .map(r -> ((LlmMessage.User) r.messages().get(0)).text()).orElseThrow();
    }

    /** The tool results the Reviewer got back after its proposal (the refusal, if any). */
    String correction() {
      return requests.stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE && r.messages().size() > 1)
          .findFirst().map(r -> r.messages().stream().filter(LlmMessage.User.class::isInstance)
              .map(LlmMessage.User.class::cast).flatMap(u -> u.toolResults().stream())
              .filter(x -> x.isError()).map(x -> x.content()).collect(Collectors.joining("\n")))
          .orElse("");
    }
  }

  @TestConfiguration
  static class Model {
    @Bean
    CitingLlm citingLlm() {
      return new CitingLlm();
    }
  }

  static final String A_TEXT = "# Org A rules\nProof of a local address must carry a blue lantern stamp.";
  static final String B_TEXT = "# Org B rules\nProof of a local address must be a signed lease with two witnesses.";
  static final String A_OTHER_TEXT = "# Org A other checklist\nProof of a local address is a tax letter only.";

  @Autowired MockMvc mvc;
  @Autowired CitingLlm llm;

  /** One review of org {@code s}, citing {@code chunkId}: the packet as staff see it once it ended. */
  JsonNode review(KnowledgeTestSupport k, MockHttpSession s, String chunkId) throws Exception {
    llm.requests.clear();
    llm.cite = chunkId;
    return k.finishedPacket(s, k.uploadPacket(s));
  }

  static List<JsonNode> citing(JsonNode packet, String chunkId) {
    List<JsonNode> out = new ArrayList<>();
    for (JsonNode f : packet.get("findings")) {
      for (JsonNode c : f.get("citations")) {
        if (c.get("chunkId").asText().equals(chunkId)) {
          out.add(c);
        }
      }
    }
    return out;
  }

  @Test
  void aPolicyIsCitedOnlyInItsOwnOrganizationsReviews() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var alex = k.signIn("alex@example.org", KnowledgeTestSupport.SEED);
    var bea = k.organization("Policy org B", "bea@policy-b.example");

    // DR-12: the upload answers at once, QUEUED; indexing runs in the background.
    var queued = json(k.uploadPolicy(alex, "library-card", "warmup.md", "# Warm up\nProof of a local address.")
        .andExpect(status().isAccepted()));
    assertThat(queued.get(0).get("status").asText()).isEqualTo("QUEUED");
    String policyA = k.readyPolicy(alex, "library-card", "a-rules.md", A_TEXT);
    String policyB = k.readyPolicy(bea, "library-card", "b-rules.md", B_TEXT);
    String policyAOther = k.readyPolicy(alex, "onboarding-ma", "a-other.md", A_OTHER_TEXT);
    String madeUp = "policy:" + UUID.randomUUID() + "#1";

    // Positive control: org A's own policy is retrieved, cited, verified and shown as its own.
    JsonNode own = review(k, alex, policyA);
    assertThat(citing(own, policyA)).singleElement().satisfies(c -> {
      assertThat(c.get("scope").asText()).isEqualTo("ORG");
      assertThat(c.get("resolves").asBoolean()).isTrue();
    });
    assertThat(llm.proposePrompt()).contains("blue lantern").doesNotContain("two witnesses")
        .doesNotContain("tax letter");
    JsonNode audit = json(mvc.perform(get("/api/packets/" + own.get("packetId").asText() + "/audit").session(alex))
        .andExpect(status().isOk()));
    assertThat(retrievedChunks(audit)).contains(policyA).doesNotContain(policyB, policyAOther);
    String ownPacket = own.get("packetId").asText();

    // Another organization's id is refused exactly like a made-up one (no existence oracle).
    JsonNode crossed = review(k, alex, policyB);
    assertThat(citing(crossed, policyB)).isEmpty();
    String refusedOther = llm.correction().replace(policyB, "<id>");
    review(k, alex, madeUp);
    String refusedMadeUp = llm.correction().replace(madeUp, "<id>");
    assertThat(refusedOther).contains("<id> is not a chunkId of this corpus").isEqualTo(refusedMadeUp);

    // The same organization's policy for another checklist doesn't leak into this one.
    assertThat(citing(review(k, alex, policyAOther), policyAOther)).isEmpty();
    assertThat(llm.correction()).contains("is not a chunkId of this corpus");

    // The other direction: org B cites its own, never org A's.
    assertThat(citing(review(k, bea, policyB), policyB)).singleElement()
        .satisfies(c -> assertThat(c.get("scope").asText()).isEqualTo("ORG"));
    assertThat(llm.proposePrompt()).contains("two witnesses").doesNotContain("blue lantern");
    assertThat(citing(review(k, bea, policyA), policyA)).isEmpty();
    assertThat(llm.correction()).contains("is not a chunkId of this corpus");

    // The citation panel: own passage for A, the unknown-passage answer for B.
    String path = "/api/plugins/{pluginId}/passages/{chunkId}";
    assertThat(json(mvc.perform(get(path, "library-card", policyA).session(alex)).andExpect(status().isOk())).get("scope").asText())
        .isEqualTo("ORG");
    assertThat(json(mvc.perform(get(path, "library-card", policyA).session(bea)).andExpect(status().isNotFound())).get("message").asText())
        .isEqualTo("This checklist has no rule passage " + policyA + ".");

    // KL-02: once removed, the policy is never retrieved or citable again; the old report keeps it as A's own.
    String documentA = policyA.substring("policy:".length(), policyA.indexOf('#'));
    mvc.perform(delete("/api/admin/knowledge/" + documentA).session(alex)).andExpect(status().isNoContent());
    assertThat(json(mvc.perform(get("/api/admin/knowledge").session(alex))).findValuesAsText("documentId"))
        .doesNotContain(documentA);
    assertThat(json(mvc.perform(get(path, "library-card", policyA).session(alex)).andExpect(status().isNotFound())).get("message").asText())
        .isEqualTo("This policy document was removed.");
    assertThat(citing(review(k, alex, policyA), policyA)).isEmpty();
    assertThat(llm.proposePrompt()).doesNotContain("blue lantern");
    JsonNode old = json(mvc.perform(get("/api/packets/" + ownPacket).session(alex)).andExpect(status().isOk()));
    assertThat(citing(old, policyA)).singleElement().satisfies(c -> {
      assertThat(c.get("scope").asText()).isEqualTo("ORG");
      assertThat(c.get("resolves").asBoolean()).isTrue();
    });
  }

  @SuppressWarnings("unchecked")
  static List<String> retrievedChunks(JsonNode audit) {
    List<String> out = new ArrayList<>();
    for (JsonNode e : audit) {
      if (e.get("eventType").asText().equals("RETRIEVAL") && e.get("payload").has("chunkIds")) {
        e.get("payload").get("chunkIds").forEach(c -> out.add(c.asText()));
      }
    }
    return out;
  }
}
