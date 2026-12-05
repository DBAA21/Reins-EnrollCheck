package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * What the staff frontend needs beyond SPEC section 4: the citation side panel's passages, the applicant role, the
 * email's subject and recipient name, and the frontend's own routes served by the web app.
 */
@SpringBootTest
@AutoConfigureMockMvc
@WithOrgUser
class FrontendApiExtrasTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
    r.add("enrollcheck.web.llm", () -> "fake");
  }

  @Autowired MockMvc mvc;

  private JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  static final String CHUNK = "eec-606-cmr-7#606-cmr-7-04-7-children-s-records";
  static final String PASSAGE = "/api/plugins/{pluginId}/passages/{chunkId}";

  @Test
  void aCitedPassageComesWithItsSourceAndWhyItApplies() throws Exception {
    JsonNode p = json(mvc.perform(get(PASSAGE, "daycare-ma", CHUNK)).andExpect(status().isOk()));
    assertThat(p.get("chunkId").asText()).isEqualTo("eec-606-cmr-7#606-cmr-7-04-7-children-s-records");
    assertThat(p.get("sectionLabel").asText()).startsWith("606 CMR 7.04(7)");
    assertThat(p.get("source").asText()).startsWith("606 CMR 7.00");
    assertThat(p.get("paragraphs")).isNotEmpty();
    assertThat(p.get("paragraphs").get(0).asText()).isNotBlank();
    assertThat(p.has("highlight")).isFalse();
    assertThat(p.get("whyApplies").asText()).startsWith("This rule is behind");

    JsonNode forDc02 = json(mvc.perform(get(PASSAGE, "daycare-ma", CHUNK).param("requirementId", "DC-02")));
    assertThat(forDc02.get("whyApplies").asText()).isEqualTo("This is the rule behind the requirement: "
        + "Physical examination statement on file, signed, from an exam within the last 12 months.");
  }

  @Test
  void theSecondPluginsPassagesOpenTheSameWay() throws Exception {
    var plugin = PluginRegistry.fromClasspath().find("onboarding-ma").orElseThrow();
    String chunk = plugin.requirements().requirement("OB-01").orElseThrow().citations().get(0);
    JsonNode p = json(mvc.perform(get(PASSAGE, "onboarding-ma", chunk))
        .andExpect(status().isOk()));
    assertThat(p.get("chunkId").asText()).isEqualTo(chunk);
    assertThat(p.get("source").asText()).isNotBlank();
  }

  @Test
  void anUnknownPassageOrDomainIsNotFound() throws Exception {
    mvc.perform(get(PASSAGE, "daycare-ma", "eec-606-cmr-7#nope")).andExpect(status().isNotFound());
    mvc.perform(get(PASSAGE, "nope", CHUNK)).andExpect(status().isNotFound());
  }

  @Test
  void eachDomainNamesItsApplicantRole() throws Exception {
    JsonNode plugins = json(mvc.perform(get("/api/plugins")).andExpect(status().isOk()));
    Map<String, String> roles = new java.util.HashMap<>();
    plugins.forEach(p -> roles.put(p.get("id").asText(), p.path("applicantRole").asText(null)));
    assertThat(roles).containsEntry("daycare-ma", "Family").containsEntry("onboarding-ma", "Employee")
        .containsEntry("library-card", "Applicant");
  }

  @Test
  void anEmailGetsItsSubjectAndRecipientNameFromThePlugin() {
    var plugin = PluginRegistry.fromClasspath().find("daycare-ma").orElseThrow();
    var s = new StoredPacket("p-1", "daycare-ma", Map.of("childName", "Jordan Sample", "parentName", "Casey Sample"),
        LocalDate.of(2026, 9, 1), List.of(), Instant.now(), PacketStatus.NEEDS_APPROVAL, null, null, null, null,
        Map.of(), null, org.enrollcheck.core.store.OrgId.random().toString());
    var view = new ApiViews.ActionView("6f1c1d1e-0000-4000-8000-0000000000a1", "p-1", "daycare-ma", "Jordan Sample", "reminder_email", "parent",
        "", "casey@example.org", "", "Hello", List.of(), "PENDING_APPROVAL", Instant.now(), 0, 3, null, null, null,
        null, null, null, null).addressed(plugin, s);
    assertThat(view.subject()).isEqualTo("Enrollment records for Jordan Sample: items still needed");
    assertThat(view.recipientName()).isEqualTo("Casey Sample");

    var unknownType = new ApiViews.ActionView("6f1c1d1e-0000-4000-8000-0000000000a2", "p-1", "daycare-ma", "Jordan Sample", "other", "parent",
        "", "", "", "Hello", List.of(), "PENDING_APPROVAL", Instant.now(), 0, 3, null, null, null, null, null, null,
        null).addressed(plugin, s);
    assertThat(unknownType.subject()).isEmpty();
    assertThat(unknownType.recipientName()).isEmpty();
  }

  @Test
  @WithAnonymousUser
  void theFrontendsRoutesGetItsIndexPage() throws Exception {
    // "/" is Spring Boot's welcome page: a forward to index.html, which MockMvc reports rather than follows.
    assertThat(mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse().getForwardedUrl())
        .isEqualTo("index.html");
    for (String route : List.of("/new", "/packets/p-123", "/packets/p-123/audit", "/approvals", "/design")) {
      String body = mvc.perform(get(route)).andExpect(status().isOk()).andReturn().getResponse()
          .getContentAsString();
      assertThat(body).as(route).contains("frontend-index-marker");
    }
    mvc.perform(get("/assets/missing.js")).andExpect(status().isNotFound());
  }

  @Test
  void anUnknownApiPathIsStillNotFound() throws Exception {
    mvc.perform(get("/api/nope")).andExpect(status().isNotFound());
  }
}
