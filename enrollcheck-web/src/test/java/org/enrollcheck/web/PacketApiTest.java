package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/** M1 through the REST API: GET /api/plugins, POST/GET /api/packets, with the offline LLM (no key, no cost). */
@SpringBootTest
@AutoConfigureMockMvc
@WithOrgUser
class PacketApiTest {

  @TempDir static Path data;

  static final Path STUB = Path.of("..", "plugin-stub", "samples");

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
    r.add("enrollcheck.web.llm", () -> "fake");
  }

  @Autowired MockMvc mvc;
  @Autowired org.enrollcheck.core.store.UserStore users;
  @Autowired org.enrollcheck.core.store.AuditStore auditStore;

  @Value("${server.address}") String address;

  private JsonNode json(org.springframework.test.web.servlet.ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private static MockMultipartFile file(Path p) throws Exception {
    return new MockMultipartFile("files", p.getFileName().toString(), "application/octet-stream", Files.readAllBytes(p));
  }

  private static MockMultipartHttpServletRequestBuilder upload(String pluginId, String applicant) {
    var b = multipart("/api/packets");
    if (pluginId != null) {
      b.param("pluginId", pluginId);
    }
    if (applicant != null) {
      b.param("applicant", applicant);
    }
    return b;
  }

  private static final String APPLICANT =
      "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"riley@example.org\"}";

  /** Polls GET /api/packets/{id} until the review has finished or waits for a decision. */
  private JsonNode awaitReport(String packetId) throws Exception {
    return awaitStatus(packetId, java.util.Set.of("DONE", "FAILED", "NEEDS_APPROVAL"));
  }

  private JsonNode awaitStatus(String packetId, java.util.Set<String> statuses) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      JsonNode p = json(mvc.perform(get("/api/packets/" + packetId)).andExpect(status().isOk()));
      if (statuses.contains(p.get("status").asText())) {
        return p;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("packet " + packetId + " did not reach " + statuses + " in 30 s");
  }

  private int packetCount() throws Exception {
    return json(mvc.perform(get("/api/packets")).andExpect(status().isOk())).size();
  }

  @Test
  void listensOnLocalhostByDefault() {
    assertThat(address).isEqualTo("127.0.0.1");
  }

  @Test
  void pluginsListEveryDomainWithItsFormAndDocumentTypes() throws Exception {
    JsonNode plugins = json(mvc.perform(get("/api/plugins")).andExpect(status().isOk()));
    assertThat(plugins.findValuesAsText("id")).contains("daycare-ma", "library-card");
    JsonNode stub = null;
    for (JsonNode p : plugins) {
      if (p.get("id").asText().equals("library-card")) {
        stub = p;
      }
    }
    assertThat(stub.get("displayName").asText()).isEqualTo("Library card application (example)");
    assertThat(stub.get("applicantFields").get(1).get("type").asText()).isEqualTo("choice");
    assertThat(stub.get("applicantFields").get(1).get("options").get(0).get("value").asText()).isEqualTo("local");
    assertThat(stub.get("applicantFields").get(0).has("options")).isFalse();
    assertThat(stub.get("documentTypes").findValuesAsText("id")).containsExactly("application_form", "proof_of_address");
    assertThat(stub.get("upload").get("accept").toString()).contains(".pdf", ".txt", ".md", ".zip");
  }

  @Test
  void aStubPacketGoesFromUploadToReport() throws Exception {
    var form = STUB.resolve("missing-address/application_form.md");
    JsonNode created = json(mvc.perform(upload("library-card", APPLICANT).file(file(form))
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted()));
    String id = created.get("packetId").asText();

    JsonNode p = awaitReport(id);

    // The document request waits for a signed-in person (FR-16); the findings are already shown.
    assertThat(p.get("status").asText()).isEqualTo("NEEDS_APPROVAL");
    assertThat(p.get("phase").asText()).isEqualTo("PREPARING");
    assertThat(p.get("applicantName").asText()).isEqualTo("Riley Sample");
    assertThat(p.get("sessionId").asText()).isNotBlank();
    assertThat(p.get("documents").get(0).get("label").asText()).isEqualTo("Library card application");
    assertThat(p.get("documents").get(0).get("pages").asInt()).isEqualTo(1);
    JsonNode finding = p.get("findings").get(0);
    assertThat(p.get("findings")).hasSize(1);
    assertThat(finding.get("type").asText()).isEqualTo("MISSING");
    assertThat(finding.get("status").asText()).isEqualTo("VERIFIED");
    assertThat(finding.get("summary").asText()).isEqualTo("Proof of address is missing.");
    assertThat(finding.get("citations").get(0).get("sectionLabel").asText()).isEqualTo("2 Proof of address");
    assertThat(finding.get("citations").get(0).get("resolves").asBoolean()).isTrue();
    assertThat(p.get("requirements").get(0).get("status").asText()).isEqualTo("ISSUE");
    assertThat(p.get("needsApplicant").asInt()).isEqualTo(1);
    // The frontend contract: ISO-8601 times, and nullable fields sent as null rather than left out.
    assertThat(Instant.parse(p.get("createdAt").asText())).isBeforeOrEqualTo(Instant.now());
    assertThat(finding.has("documentId")).isTrue();
    assertThat(finding.get("documentId").isNull()).isTrue();
    assertThat(finding.get("evidence").get(0).has("page")).isTrue();
    assertThat(finding.get("evidence").get(0).get("packetDocuments").get(0).asText()).isEqualTo("d1");
    JsonNode waiting = p.get("actions").get(0);
    assertThat(waiting.get("status").asText()).isEqualTo("PENDING_APPROVAL");
    String actionId = waiting.get("actionId").asText();
    assertThat(java.util.UUID.fromString(actionId)).as("DR-02: a UUID, no per-packet counter").isNotNull();
    assertThat(waiting.get("recipientEmail").asText()).isEqualTo("riley@example.org");
    assertThat(Instant.parse(waiting.get("escalatesAt").asText())).isAfter(Instant.parse(waiting.get("createdAt").asText()));

    JsonNode decided = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .post("/api/approvals/" + actionId).contentType("application/json").content("{\"decision\":\"APPROVE\"}"))
        .andExpect(status().isOk()));
    assertThat(decided.get("decidedBy").asText()).isEqualTo("dana");

    p = awaitStatus(id, java.util.Set.of("DONE", "FAILED"));
    assertThat(p.get("status").asText()).isEqualTo("DONE");
    assertThat(p.get("phase").asText()).isEqualTo("DONE");
    JsonNode executed = p.get("actions").get(0);
    assertThat(executed.get("status").asText()).isEqualTo("EXECUTED");
    assertThat(executed.get("decidedBy").asText()).isEqualTo("dana");
    // FR-18: the approved email is in the organization's outbox (a store record, not a file).
    assertThat(executed.get("outboxFile").asText()).startsWith("outbox:");
    assertThat(json(mvc.perform(get("/api/outbox")).andExpect(status().isOk())).findValuesAsText("packetId"))
        .contains(id);

    JsonNode list = json(mvc.perform(get("/api/packets")).andExpect(status().isOk()));
    assertThat(list.findValuesAsText("packetId")).contains(id);
    // DS-07, TI-03: the upload is in the FileStore under the packet's organization.
    String orgId = users.findByEmail("dana@example.org").orElseThrow().orgId().toString();
    assertThat(data.resolve(orgId).resolve("packets").resolve(id)).isDirectory();
  }

  @Test
  void aCompletePacketHasNoIssues() throws Exception {
    var dir = STUB.resolve("complete");
    String id = json(mvc.perform(upload("library-card", APPLICANT)
            .file(file(dir.resolve("application_form.md"))).file(file(dir.resolve("proof_of_address.txt")))
            .param("documentTypes",
                "{\"application_form.md\":\"application_form\",\"proof_of_address.txt\":\"proof_of_address\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
    JsonNode p = awaitReport(id);
    assertThat(p.get("status").asText()).isEqualTo("DONE");
    assertThat(p.get("findings")).isEmpty();
    assertThat(p.get("requirements").get(0).get("status").asText()).isEqualTo("COMPLETE");

    // FR-26: run it again: a new entry linked to the first, with its own review.
    String again = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .post("/api/packets/" + id + "/rerun")).andExpect(status().isAccepted())).get("packetId").asText();
    assertThat(again).isNotEqualTo(id);
    JsonNode second = awaitReport(again);
    assertThat(second.get("rerunOf").asText()).isEqualTo(id);
    assertThat(second.get("sessionId").asText()).isNotEqualTo(p.get("sessionId").asText());
    assertThat(json(mvc.perform(get("/api/packets"))).findValuesAsText("packetId")).contains(id, again);
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/packets/p-nope/rerun"))
        .andExpect(status().isNotFound());
  }

  /**
   * A requirement is complete only when every check passed. The offline LLM extracts no fields, so the daycare
   * checks that need them can't decide: those requirements are NOT_CHECKED, not COMPLETE.
   */
  @Test
  void aRequirementWhoseChecksCouldNotDecideIsNotShownComplete() throws Exception {
    var dir = Path.of("..", "plugin-daycare-ma", "samples", "missing-exam");
    var b = upload("daycare-ma", "{\"childName\":\"Jordan Avery Sample\",\"childDateOfBirth\":\"2023-05-17\","
        + "\"enrollmentStartDate\":\"2026-09-08\",\"parentName\":\"Casey Sample\",\"parentEmail\":\"casey@example.org\"}");
    b.file(file(dir.resolve("face_sheet.md"))).file(file(dir.resolve("immunization_record.md")))
        .file(file(dir.resolve("enrollment_agreement.md")))
        .param("documentTypes", "{\"face_sheet.md\":\"emergency-contacts\",\"immunization_record.md\":"
            + "\"immunization-record\",\"enrollment_agreement.md\":\"enrollment-agreement\"}");
    String id = json(mvc.perform(b).andExpect(status().isAccepted())).get("packetId").asText();

    JsonNode p = awaitReport(id);

    assertThat(p.get("status").asText()).isEqualTo("NEEDS_APPROVAL");
    java.util.Map<String, String> byReq = new java.util.TreeMap<>();
    p.get("requirements").forEach(r -> byReq.put(r.get("requirementId").asText(), r.get("status").asText()));
    // DC-01 and DC-04 have signature and date checks that need extracted fields. (DC-03's contact count and
    // DC-05's consistency check pass with nothing extracted: a known issue of those checks, reopened M2.)
    assertThat(byReq).containsEntry("DC-02", "ISSUE").containsEntry("DC-01", "NOT_CHECKED")
        .containsEntry("DC-04", "NOT_CHECKED");
    assertThat(p.get("findings").get(0).get("summary").asText()).isEqualTo("Physical examination statement is missing.");
  }

  /** UI-03: a file may be left untagged; the packet still reviews and the Reviewer classifies the file. */
  @Test
  void anUntaggedFileStillReviews() throws Exception {
    var form = STUB.resolve("complete/application_form.md");
    String id = json(mvc.perform(upload("library-card", APPLICANT).file(file(form))).andExpect(status().isAccepted()))
        .get("packetId").asText();
    JsonNode p = awaitReport(id);
    assertThat(p.get("status").asText()).isIn("DONE", "NEEDS_APPROVAL");
    assertThat(p.get("documents").get(0).get("typeId").asText()).isEqualTo("untagged");
  }

  /** UI-02 and FR-01: refused before any review starts, with a plain message, and nothing is stored. */
  @Test
  void badUploadsAreRefusedWithAPlainMessageAndStartNoReview() throws Exception {
    int before = packetCount();
    var form = STUB.resolve("missing-address/application_form.md");
    var docx = new MockMultipartFile("files", "letter.docx", "application/octet-stream", new byte[] {1, 2, 3});

    JsonNode e = json(mvc.perform(upload("library-card", APPLICANT).file(docx)).andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).isEqualTo("letter.docx can't be used: upload PDF, TXT or MD files, or one zip of them.");

    String typed = "{\"application_form.md\":\"application_form\"}";
    e = json(mvc.perform(upload("library-card", "{\"residency\":\"local\",\"email\":\"riley@example.org\"}").file(file(form))
            .param("documentTypes", typed))
        .andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).isEqualTo("Applicant name is required.");

    e = json(mvc.perform(upload("library-card",
            "{\"applicantName\":\"R\",\"residency\":\"mars\",\"email\":\"nope\",\"extra\":\"x\"}").file(file(form))
            .param("documentTypes", typed))
        .andExpect(status().isBadRequest()));
    assertThat(e.get("problems").toString()).contains("Residency must be one of: local, nonlocal.",
        "Applicant email must be an email address.", "The form has no field called extra.");

    e = json(mvc.perform(upload("no-such-domain", APPLICANT).file(file(form)).param("documentTypes", typed))
        .andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).isEqualTo("Choose one of the installed checklists.");

    e = json(mvc.perform(upload("library-card", APPLICANT)).andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).isEqualTo("Add at least one document.");

    e = json(mvc.perform(upload("library-card", APPLICANT).file(file(form))
            .param("documentTypes", "{\"application_form.md\":\"made-up\"}"))
        .andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).contains("not one this checklist uses");

    e = json(mvc.perform(upload("library-card", "not json").file(file(form)).param("documentTypes", typed))
        .andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).contains("applicant part");

    assertThat(packetCount()).isEqualTo(before);
  }

  /** A text file that isn't valid UTF-8 or a broken PDF fails in the core's ManifestLoader: still a plain 400. */
  @Test
  void aDocumentTheCoreCannotReadIsRefused() throws Exception {
    int before = packetCount();
    // Starts like a PDF (DR-13's content check passes) but is broken inside, so the core can't read it.
    var pdf = new MockMultipartFile("files", "scan.pdf", "application/pdf", "%PDF-1.4 broken".getBytes());
    JsonNode e = json(mvc.perform(upload("library-card", APPLICANT).file(pdf)
            .param("documentTypes", "{\"scan.pdf\":\"proof_of_address\"}"))
        .andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).startsWith("The documents could not be read:");
    assertThat(packetCount()).isEqualTo(before);
  }

  @Test
  void anUnknownPacketIs404() throws Exception {
    JsonNode e = json(mvc.perform(get("/api/packets/p-nope")).andExpect(status().isNotFound()));
    assertThat(e.get("message").asText()).isEqualTo("There is no packet p-nope.");
  }

  /** UI-12: Spring's own request errors keep their status and get a plain message, never a 500. */
  @Test
  void requestErrorsArePlainAndKeepTheirStatus() throws Exception {
    JsonNode e = json(mvc.perform(get("/api/nothing-here")).andExpect(status().isNotFound()));
    assertThat(e.get("message").asText()).isEqualTo("There is nothing at this address.");
    e = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/packets"))
        .andExpect(status().isMethodNotAllowed()));
    assertThat(e.get("message").asText()).isEqualTo("This address doesn't accept that kind of request.");
    e = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/packets")
            .contentType("application/json").content("{}"))
        .andExpect(status().isUnsupportedMediaType()));
    assertThat(e.get("message").asText()).isEqualTo("Send the upload as a multipart form.");
  }

  /** FR-29: the daycare form marks the date of birth; the audit API and its download never show it. */
  @Test
  void aSensitiveValueIsFlaggedAndMaskedInTheAuditLog() throws Exception {
    JsonNode plugins = json(mvc.perform(get("/api/plugins")));
    JsonNode dobField = null;
    for (JsonNode p : plugins) {
      for (JsonNode f : p.get("applicantFields")) {
        if (p.get("id").asText().equals("daycare-ma") && f.get("id").asText().equals("childDateOfBirth")) {
          dobField = f;
        }
      }
    }
    assertThat(dobField.get("sensitive").asText()).isEqualTo("dob");

    var dir = Path.of("..", "plugin-daycare-ma", "samples", "missing-exam");
    var b = upload("daycare-ma", "{\"childName\":\"Jordan Avery Sample\",\"childDateOfBirth\":\"2023-05-17\","
        + "\"enrollmentStartDate\":\"2026-09-08\",\"parentName\":\"Casey Sample\",\"parentEmail\":\"casey@example.org\"}");
    b.file(file(dir.resolve("face_sheet.md"))).file(file(dir.resolve("immunization_record.md")))
        .file(file(dir.resolve("enrollment_agreement.md")))
        .param("documentTypes", "{\"face_sheet.md\":\"emergency-contacts\",\"immunization_record.md\":"
            + "\"immunization-record\",\"enrollment_agreement.md\":\"enrollment-agreement\"}");
    String id = json(mvc.perform(b).andExpect(status().isAccepted())).get("packetId").asText();
    JsonNode p = awaitReport(id);
    JsonNode dob = null;
    for (JsonNode v : p.get("applicant")) {
      if (v.get("fieldId").asText().equals("childDateOfBirth")) {
        dob = v;
      }
    }
    assertThat(dob.get("sensitive").asText()).isEqualTo("dob");

    String audit = mvc.perform(get("/api/packets/" + id + "/audit")).andReturn().getResponse().getContentAsString();
    String raw = mvc.perform(get("/api/packets/" + id + "/audit?format=jsonl")).andReturn().getResponse()
        .getContentAsString();
    assertThat(audit).contains("••••").doesNotContain("2023-05-17");
    assertThat(raw).doesNotContain("2023-05-17");
    // The unmasked audit log stays in the audit store for the operator.
    String sessionId = Json.mapper().readTree(raw.lines().findFirst().orElseThrow()).get("sessionId").asText();
    var orgId = users.findByEmail("dana@example.org").orElseThrow().orgId();
    assertThat(Json.mapper().writeValueAsString(auditStore.events(orgId, sessionId))).contains("2023-05-17");
  }
}
