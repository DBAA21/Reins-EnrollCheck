package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.OfflineLlmClient;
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
 * KL-04 and UI-14 through the web API: organization A adds a requirement citing its own policy. A's packet gets the
 * added requirement's finding, verified, cited as "Your policy" next to a finding cited as "Regulation", and a
 * checklist row; undoing the change while that review runs doesn't change it (the review keeps its snapshot), and the
 * packet still shows it afterwards; a re-run uses the current requirements (FR-26). Organization B never sees A's
 * requirement, packet or policy. A finding whose citations resolve can't be marked reviewed (FR-28, review H2).
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class OrgRequirementFindingTest {

  /** The offline model behind a gate: while the gate is shut, every call waits (without blocking a thread). */
  static final class GatedLlm implements LlmClient {
    final OfflineLlmClient offline = new OfflineLlmClient();
    volatile CompletableFuture<Void> gate = CompletableFuture.completedFuture(null);

    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      return gate.thenCompose(v -> offline.complete(request));
    }

    @Override
    public String model() {
      return "gated-fake";
    }

    @Override
    public String provider() {
      return "offline";
    }
  }

  @TestConfiguration
  static class Model {
    @Bean
    GatedLlm gatedLlm() {
      return new GatedLlm();
    }
  }

  @Autowired MockMvc mvc;
  @Autowired GatedLlm llm;

  static List<JsonNode> findings(JsonNode packet, String requirementId) {
    List<JsonNode> out = new ArrayList<>();
    packet.get("findings").forEach(f -> {
      if (f.get("requirementId").asText().equals(requirementId)) {
        out.add(f);
      }
    });
    return out;
  }

  static JsonNode row(JsonNode packet, String requirementId) {
    for (JsonNode r : packet.get("requirements")) {
      if (r.get("requirementId").asText().equals(requirementId)) {
        return r;
      }
    }
    return null;
  }

  @Test
  void anAddedRequirementIsCitedAsYourPolicyAndKeptByItsReview() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    MockHttpSession a = k.organization("Requirement org A", "ava@requirement-a.example");
    MockHttpSession b = k.organization("Requirement org B", "bo@requirement-b.example");
    String chunk = k.readyPolicy(a, "library-card", "desk rules.md",
        "# Desk rules\nEvery applicant brings a second proof of address.");
    String change = json(mvc.perform(post("/api/admin/requirements").session(a).contentType("application/json")
        .content("{\"type\":\"ADD\",\"pluginId\":\"library-card\",\"description\":\"A second proof of address\","
            + "\"documentType\":\"proof_of_address\",\"policyChunkId\":\"" + chunk + "\"}"))
        .andExpect(status().isCreated())).get("overrideId").asText();

    // The review starts and waits on the model; the change is undone meanwhile.
    llm.gate = new CompletableFuture<>();
    String id;
    try {
      id = k.uploadPacket(a);
      assertThat(json(mvc.perform(get("/api/packets/" + id).session(a))).get("status").asText())
          .isEqualTo("REVIEWING");
      mvc.perform(delete("/api/admin/requirements/" + change).session(a)).andExpect(status().isNoContent());
    } finally {
      llm.gate.complete(null);
    }
    JsonNode packet = k.finishedPacket(a, id);
    assertThat(packet.get("status").asText()).isNotEqualTo("FAILED");

    // The added requirement's finding: verified, citing A's policy as its own ("Your policy").
    assertThat(findings(packet, "ORG-1")).singleElement().satisfies(f -> {
      assertThat(f.get("findingId").asText()).isEqualTo("ORG-1:presence#1");
      assertThat(f.get("status").asText()).isEqualTo("VERIFIED");
      assertThat(f.get("supported").asBoolean()).isTrue();
      JsonNode c = f.get("citations").get(0);
      assertThat(c.get("chunkId").asText()).isEqualTo(chunk);
      assertThat(c.get("scope").asText()).isEqualTo("ORG");
      assertThat(c.get("resolves").asBoolean()).isTrue();
      assertThat(c.get("ruleName").asText()).isEqualTo("A second proof of address");
    });
    // ...next to the checklist's own finding, cited as "Regulation".
    assertThat(findings(packet, "LC-01")).isNotEmpty().allSatisfy(f -> assertThat(f.get("citations"))
        .allSatisfy(c -> assertThat(c.get("scope").asText()).isEqualTo("SHARED")));
    assertThat(row(packet, "ORG-1").get("status").asText()).isEqualTo("ISSUE");
    assertThat(row(packet, "ORG-1").get("name").asText()).isEqualTo("A second proof of address");

    // FR-28, review H2: its sources check out, so it can't be marked reviewed.
    mvc.perform(post("/api/packets/{id}/findings/{f}/review", id, "ORG-1:presence#1").session(a)
        .contentType("application/json").content("{}")).andExpect(status().isConflict());

    // B: no ORG-1 in its own review; A's packet and policy are not found.
    String bId = k.uploadPacket(b);
    JsonNode bPacket = k.finishedPacket(b, bId);
    assertThat(findings(bPacket, "ORG-1")).isEmpty();
    assertThat(row(bPacket, "ORG-1")).isNull();
    assertThat(findings(bPacket, "LC-01")).isNotEmpty();
    mvc.perform(get("/api/packets/" + id).session(b)).andExpect(status().isNotFound());
    mvc.perform(get("/api/plugins/{p}/passages/{c}", "library-card", chunk).session(b))
        .andExpect(status().isNotFound());

    // FR-26: a re-run uses the requirements as they are now (the change was undone).
    String again = json(mvc.perform(post("/api/packets/" + id + "/rerun").session(a)).andExpect(status().isAccepted()))
        .get("packetId").asText();
    JsonNode rerun = k.finishedPacket(a, again);
    assertThat(findings(rerun, "ORG-1")).isEmpty();
    assertThat(row(rerun, "ORG-1")).isNull();
    // The first packet still shows the requirement it was reviewed with.
    assertThat(row(k.awaitPacket(a, id, Set.of("DONE", "NEEDS_APPROVAL")), "ORG-1")).isNotNull();
  }
}
