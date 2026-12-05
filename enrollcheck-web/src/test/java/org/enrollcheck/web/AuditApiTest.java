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
import java.util.List;
import java.util.Set;
import org.enrollcheck.core.model.Citation;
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

/** UI-10 audit log, UI-07 dismiss, FR-28 review mark, FR-30 reveal and the outbox, through the API. */
@SpringBootTest
@AutoConfigureMockMvc
class AuditApiTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
  }

  @Autowired MockMvc mvc;
  @Autowired PacketRepository store;
  @Autowired org.enrollcheck.core.store.UserStore users;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private MockHttpSession dana() throws Exception {
    var session = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(session).contentType("application/json")
        .content("{\"email\":\"dana@example.org\",\"password\":\"test-only-seed-password\"}"))
        .andExpect(status().isOk());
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

  /** The stub packet without its proof of address, approved by dana: one finding, one outbox file. */
  private String reviewedAndApproved(MockHttpSession s) throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    String id = json(mvc.perform(multipart("/api/packets").session(s)
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown", Files.readAllBytes(form)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
    await(s, id, Set.of("NEEDS_APPROVAL"));
    String actionId = json(mvc.perform(get("/api/packets/" + id).session(s))).get("actions").get(0).get("actionId")
        .asText();
    mvc.perform(post("/api/approvals/" + actionId).session(s).contentType("application/json")
        .content("{\"decision\":\"APPROVE\"}")).andExpect(status().isOk());
    await(s, id, Set.of("DONE"));
    return id;
  }

  @Test
  void theAuditLogHasAPlainLineForEveryEventAndNamesThePeople() throws Exception {
    var s = dana();
    String id = reviewedAndApproved(s);

    JsonNode audit = json(mvc.perform(get("/api/packets/" + id + "/audit").session(s)).andExpect(status().isOk()));
    assertThat(audit.size()).isGreaterThan(10);
    long prev = 0;
    for (JsonNode e : audit) {
      assertThat(e.get("summary").asText()).as("event %s", e.get("eventType")).isNotBlank();
      assertThat(e.get("seq").asLong()).isGreaterThan(prev);
      prev = e.get("seq").asLong();
    }
    JsonNode decided = null;
    for (JsonNode e : audit) {
      if (e.get("eventType").asText().equals("APPROVAL_DECIDED")) {
        decided = e;
      }
    }
    assertThat(decided.get("user").asText()).isEqualTo("dana");
    assertThat(decided.get("summary").asText()).isEqualTo("dana approved the document request");

    // Paging, and the raw download.
    JsonNode page = json(mvc.perform(get("/api/packets/" + id + "/audit?after=3&limit=2").session(s)));
    assertThat(page.findValuesAsText("seq")).containsExactly("4", "5");
    var raw = mvc.perform(get("/api/packets/" + id + "/audit?format=jsonl").session(s)).andExpect(status().isOk())
        .andReturn().getResponse();
    assertThat(raw.getHeader("Content-Disposition")).contains("attachment");
    assertThat(raw.getContentAsString().lines().count()).isEqualTo(audit.size());

    // The outbox lists the saved document request.
    JsonNode outbox = json(mvc.perform(get("/api/outbox").session(s)).andExpect(status().isOk()));
    String actionId = json(mvc.perform(get("/api/packets/" + id).session(s))).get("actions").get(0).get("actionId")
        .asText();
    assertThat(outbox.findValuesAsText("actionId")).contains(actionId);
  }

  @Test
  void aDismissedFindingIsLoggedAndNoLongerCounts() throws Exception {
    var s = dana();
    String id = reviewedAndApproved(s);
    JsonNode p = json(mvc.perform(get("/api/packets/" + id).session(s)));
    String finding = p.get("findings").get(0).get("findingId").asText();
    assertThat(p.get("needsApplicant").asInt()).isEqualTo(1);

    JsonNode e = json(mvc.perform(post("/api/packets/{id}/findings/{f}/dismiss", id, finding).session(s)
        .contentType("application/json").content("{}")).andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).isEqualTo("Say why this issue is wrong.");
    mvc.perform(post("/api/packets/{id}/findings/{f}/dismiss", id, finding).session(s)
        .contentType("application/json").content("{\"reason\":\"The proof is on the back of the form\"}"))
        .andExpect(status().isNoContent());
    mvc.perform(post("/api/packets/{id}/findings/{f}/dismiss", id, finding).session(s)
        .contentType("application/json").content("{\"reason\":\"again\"}")).andExpect(status().isConflict());

    p = json(mvc.perform(get("/api/packets/" + id).session(s)));
    assertThat(p.get("findings").get(0).get("dismissedBy").asText()).isEqualTo("dana");
    assertThat(p.get("needsApplicant").asInt()).isZero();
    JsonNode audit = json(mvc.perform(get("/api/packets/" + id + "/audit").session(s)));
    JsonNode last = audit.get(audit.size() - 1);
    assertThat(last.get("eventType").asText()).isEqualTo("FINDING_DISMISSED");
    assertThat(last.get("user").asText()).isEqualTo("dana");

    // FR-28 applies only to findings whose citations don't resolve; this one's do.
    e = json(mvc.perform(post("/api/packets/{id}/findings/{f}/review", id, finding).session(s)
        .contentType("application/json").content("{}")).andExpect(status().isConflict()));
    assertThat(e.get("message").asText()).contains("nothing to mark as reviewed");

    // FR-30: a reveal is logged with the user and the field.
    mvc.perform(post("/api/packets/" + id + "/reveals").session(s).contentType("application/json")
        .content("{\"field\":\"dob\",\"label\":\"Date of birth\"}")).andExpect(status().isNoContent());
    audit = json(mvc.perform(get("/api/packets/" + id + "/audit").session(s)));
    assertThat(audit.get(audit.size() - 1).get("summary").asText()).isEqualTo("dana showed a hidden value: Date of birth");
  }

  /** FR-28: a finding whose citation doesn't resolve is shown as unsupported, and a person can mark it reviewed. */
  @Test
  void anUnsupportedFindingCanBeMarkedReviewed() throws Exception {
    var s = dana();
    String id = reviewedAndApproved(s);
    var orgId = users.findByEmail("dana@example.org").orElseThrow().orgId();
    var report = store.report(orgId, id).orElseThrow();
    var f = report.findings().get(0);
    var broken = new org.enrollcheck.core.model.Finding(f.findingId(), f.requirementId(), f.ruleId(), f.type(),
        f.origin(), f.summary(), f.description(), f.evidence(), List.of(new Citation("made-up", "nowhere#1", "?")),
        f.status(), f.verdictReason());
    store.saveReport(orgId, id, new org.enrollcheck.core.model.ReviewReport(report.sessionId(), report.packetId(),
        report.pluginId(), report.status(), report.error(), report.model(), report.startedAt(), report.finishedAt(),
        List.of(broken), report.actions(), report.counts(), report.usage(), report.trajectoryPath()));

    JsonNode p = json(mvc.perform(get("/api/packets/" + id).session(s)));
    JsonNode view = p.get("findings").get(0);
    assertThat(view.get("supported").asBoolean()).isFalse();
    assertThat(view.get("citations").get(0).get("resolves").asBoolean()).isFalse();

    mvc.perform(post("/api/packets/{id}/findings/{f}/review", id, f.findingId()).session(s)
        .contentType("application/json").content("{\"reason\":\"checked by hand\"}")).andExpect(status().isNoContent());
    p = json(mvc.perform(get("/api/packets/" + id).session(s)));
    assertThat(p.get("findings").get(0).get("reviewedBy").asText()).isEqualTo("dana");
    mvc.perform(post("/api/packets/{id}/findings/{f}/review", id, f.findingId()).session(s)
        .contentType("application/json").content("{}")).andExpect(status().isConflict());
  }
}
