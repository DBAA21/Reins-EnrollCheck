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

/** UI-13 sign-in, and the Approvals API (UI-08, FR-16, FR-19), through real sessions. */
@SpringBootTest
@AutoConfigureMockMvc
class ApprovalApiTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
  }

  @Autowired MockMvc mvc;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  /** Seeded test users (application-test.yml): {@code dana} is Staff, {@code alex} an Org admin. */
  private MockHttpSession signIn(String name, String password) throws Exception {
    var session = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(session).contentType("application/json")
        .content("{\"email\":\"" + name + "@example.org\",\"password\":\"" + password + "\"}"))
        .andExpect(status().isOk());
    return session;
  }

  private static final String SEED_PASSWORD = "test-only-seed-password";

  /** Uploads the stub packet that is missing its proof of address and waits for its document request. */
  private String waitingRequest(MockHttpSession session) throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    String id = json(mvc.perform(multipart("/api/packets").session(session)
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown", Files.readAllBytes(form)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
    await(session, id, Set.of("NEEDS_APPROVAL"));
    return id;
  }

  private JsonNode await(MockHttpSession session, String id, Set<String> statuses) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      JsonNode p = json(mvc.perform(get("/api/packets/" + id).session(session)).andExpect(status().isOk()));
      if (statuses.contains(p.get("status").asText())) {
        return p;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("packet " + id + " did not reach " + statuses);
  }

  /** The id of the packet's first action, as the API shows it. */
  private String actionId(MockHttpSession session, String packetId) throws Exception {
    return json(mvc.perform(get("/api/packets/" + packetId).session(session))).get("actions").get(0).get("actionId")
        .asText();
  }

  private ResultActions decide(MockHttpSession session, String actionId, String body) throws Exception {
    return mvc.perform(post("/api/approvals/" + actionId).session(session).contentType("application/json").content(body));
  }

  @Test
  void signInIsRequiredAndNamesTheUser() throws Exception {
    JsonNode e = json(mvc.perform(get("/api/packets")).andExpect(status().isUnauthorized()));
    assertThat(e.get("message").asText()).isEqualTo("Sign in to continue.");
    e = json(mvc.perform(post("/api/auth/login").contentType("application/json")
        .content("{\"email\":\"dana@example.org\",\"password\":\"wrong\"}")).andExpect(status().isUnauthorized()));
    assertThat(e.get("message").asText()).isEqualTo("That email and password don't match an account.");

    var dana = signIn("dana", SEED_PASSWORD);
    JsonNode me = json(mvc.perform(get("/api/me").session(dana)).andExpect(status().isOk()));
    assertThat(me.get("name").asText()).isEqualTo("dana");
    assertThat(me.get("role").asText()).isEqualTo("STAFF");
    var alex = signIn("alex", SEED_PASSWORD);
    assertThat(json(mvc.perform(get("/api/me").session(alex))).get("role").asText()).isEqualTo("ORG_ADMIN");

    mvc.perform(post("/api/auth/logout").session(dana)).andExpect(status().isNoContent());
    mvc.perform(get("/api/me").session(dana)).andExpect(status().isUnauthorized());
  }

  @Test
  void aRejectionIsRecordedWithItsUserAndReasonAndNothingRuns() throws Exception {
    var dana = signIn("dana", SEED_PASSWORD);
    String id = waitingRequest(dana);
    // Marks wait until the review has finished (its audit log is still being written).
    JsonNode early = json(mvc.perform(post("/api/packets/{id}/reveals", id).session(dana).contentType("application/json")
        .content("{\"field\":\"dob\",\"label\":\"Date of birth\"}")).andExpect(status().isConflict()));
    assertThat(early.get("message").asText()).isEqualTo("Wait until the review has finished.");
    // Nothing reaches the outbox before a decision.
    assertThat(json(mvc.perform(get("/api/outbox").session(dana))).findValuesAsText("packetId")).doesNotContain(id);
    JsonNode queue = json(mvc.perform(get("/api/approvals").session(dana)).andExpect(status().isOk()));
    String actionId = actionId(dana, id);
    assertThat(queue.get(0).get("actionId").asText()).isEqualTo(actionId);
    assertThat(java.util.UUID.fromString(actionId)).as("DR-02").isNotNull();
    assertThat(queue.get(0).get("status").asText()).isEqualTo("PENDING_APPROVAL");

    decide(dana, actionId, "{\"decision\":\"REJECT\",\"reason\":\"We already have it on paper\"}")
        .andExpect(status().isOk());
    JsonNode p = await(dana, id, Set.of("DONE"));
    JsonNode a = p.get("actions").get(0);
    assertThat(a.get("status").asText()).isEqualTo("REJECTED");
    assertThat(a.get("decidedBy").asText()).isEqualTo("dana");
    assertThat(a.get("reason").asText()).isEqualTo("We already have it on paper");
    assertThat(Instant.parse(a.get("decidedAt").asText())).isBeforeOrEqualTo(Instant.now());
    assertThat(a.has("outboxFile")).isFalse();

    // A second decision on the same request is refused.
    JsonNode e = json(decide(dana, actionId, "{\"decision\":\"APPROVE\"}").andExpect(status().isNotFound()));
    assertThat(e.get("message").asText()).isEqualTo("This document request is not waiting for a decision.");
  }

  @Test
  void anApprovalWithAnEditedDraftRunsTheEditedText() throws Exception {
    var alex = signIn("alex", SEED_PASSWORD);
    String id = waitingRequest(alex);
    String edited = "Hello Riley,\n\nPlease bring a utility bill with your address.\n";
    String body = Json.mapper().createObjectNode().put("decision", "APPROVE").put("editedDraft", edited).toString();
    decide(alex, actionId(alex, id), body).andExpect(status().isOk());

    JsonNode p = await(alex, id, Set.of("DONE"));
    JsonNode a = p.get("actions").get(0);
    assertThat(a.get("status").asText()).isEqualTo("EXECUTED");
    assertThat(a.get("decidedBy").asText()).isEqualTo("alex");
    assertThat(a.get("body").asText()).isEqualTo(edited);
    // FR-19: the edited text is what went into the outbox.
    assertThat(a.get("outboxFile").asText()).startsWith("outbox:");
    JsonNode outbox = json(mvc.perform(get("/api/outbox").session(alex)).andExpect(status().isOk()));
    assertThat(outbox.findValuesAsText("body")).contains(edited);
    // The outbox can say who edited the draft before approving it (frontend F2).
    assertThat(a.get("editedBy").asText()).isEqualTo("alex");
  }

  @Test
  void badDecisionsArePlainlyRefused() throws Exception {
    var dana = signIn("dana", SEED_PASSWORD);
    JsonNode e = json(decide(dana, "00000000-0000-0000-0000-00000000dead", "{\"decision\":\"MAYBE\"}").andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).isEqualTo("Choose Approve or Reject.");
    e = json(decide(dana, "00000000-0000-0000-0000-00000000dead", "{\"decision\":\"REJECT\",\"editedDraft\":\"x\"}").andExpect(status().isBadRequest()));
    assertThat(e.get("message").asText()).isEqualTo("An edited draft can only be approved, not rejected.");
    e = json(decide(dana, "00000000-0000-0000-0000-00000000dead", "{\"decision\":\"APPROVE\"}").andExpect(status().isNotFound()));
    assertThat(e.get("message").asText()).isEqualTo("This document request is not waiting for a decision.");
  }

  /** NFR-13: a state-changing request from another origin (even another port on localhost) is refused. */
  @Test
  void requestsFromAnotherOriginAreRefused() throws Exception {
    var dana = signIn("dana", SEED_PASSWORD);
    JsonNode e = json(mvc.perform(post("/api/auth/logout").session(dana).header("Origin", "http://localhost:9999"))
        .andExpect(status().isForbidden()));
    assertThat(e.get("message").asText()).isEqualTo("This request came from another site and was refused.");
    mvc.perform(get("/api/me").session(dana).header("Origin", "http://localhost:9999")).andExpect(status().isOk());
    mvc.perform(post("/api/auth/logout").session(dana).header("Origin", "http://localhost")).andExpect(status().isNoContent());
  }
}
