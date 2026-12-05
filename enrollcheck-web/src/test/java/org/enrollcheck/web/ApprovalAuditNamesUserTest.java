package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.store.AuditStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.UserStore;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * M3 "every approval in the audit log names its user" (FR-16, review finding 15), through the production (hand-off)
 * path: each person's decision carries decidedById, and that id is an active user of the packet's organization.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApprovalAuditNamesUserTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
  }

  @Autowired MockMvc mvc;
  @Autowired UserStore users;
  @Autowired AuditStore audit;
  @Autowired PacketRepository store;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private MockHttpSession signIn(String email) throws Exception {
    var session = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(session).contentType("application/json")
        .content("{\"email\":\"" + email + "\",\"password\":\"test-only-seed-password\"}")).andExpect(status().isOk());
    return session;
  }

  private JsonNode await(MockHttpSession s, String id, Set<String> statuses) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      JsonNode p = json(mvc.perform(get("/api/packets/" + id).session(s)).andExpect(status().isOk()));
      if (statuses.contains(p.get("status").asText())) {
        return p;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("packet " + id + " did not reach " + statuses);
  }

  private String decided(MockHttpSession s, String decision) throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    String id = json(mvc.perform(multipart("/api/packets").session(s)
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown", Files.readAllBytes(form)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
    String actionId = await(s, id, Set.of("NEEDS_APPROVAL")).get("actions").get(0).get("actionId").asText();
    mvc.perform(post("/api/approvals/" + actionId).session(s).contentType("application/json")
        .content("{\"decision\":\"" + decision + "\",\"reason\":\"checked\"}")).andExpect(status().isOk());
    await(s, id, Set.of("DONE"));
    return id;
  }

  @Test
  void everyDecisionNamesAnActiveUserOfThePacketsOrganization() throws Exception {
    var alex = signIn("alex@example.org");
    var dana = signIn("dana@example.org");
    OrgId org = users.findByEmail("alex@example.org").orElseThrow().orgId();
    var active = users.list(org).stream().filter(u -> u.active()).map(u -> u.userId().toString()).toList();

    for (String id : java.util.List.of(decided(alex, "APPROVE"), decided(dana, "REJECT"))) {
      var p = store.find(org, id).orElseThrow();
      var events = audit.events(org, p.sessionId());
      assertThat(events).filteredOn(e -> e.eventType() == EventType.APPROVAL_DECIDED).hasSize(1);
      assertThat(ApprovalAudit.unnamedDecisions(events, active::contains)).isEmpty();
      assertThat(ApprovalAudit.violations(events)).isEmpty();
      // The check does fail for an id that isn't one of this organization's users.
      assertThat(ApprovalAudit.unnamedDecisions(events, x -> false)).hasSize(1);
    }
  }
}
