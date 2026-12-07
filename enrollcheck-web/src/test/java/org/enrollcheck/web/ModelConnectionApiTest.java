package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.core.llm.ModelRole;
import org.enrollcheck.core.secrets.EncryptionService;
import org.enrollcheck.core.store.ModelConnectionStore;
import org.enrollcheck.core.store.OrgModelConnection;
import org.enrollcheck.core.store.UserStore;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The Model connection API (LM-03, LM-06, LM-07, LM-08): an Org admin connects the organization's own model per
 * role, only after the server's connection test passes; the key is stored encrypted and never returned; a review
 * then uses that model, and the other role keeps the platform default.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
@WithOrgUser("alex@example.org")
@ExtendWith(OutputCaptureExtension.class)
class ModelConnectionApiTest {

  /** A key made for this run only (DR-09); never a fixed value in the repository. */
  @org.springframework.test.context.DynamicPropertySource
  static void encryptionKey(org.springframework.test.context.DynamicPropertyRegistry r) {
    r.add("ENROLLCHECK_ENCRYPTION_KEY", SystemServicesConfigTest::freshKey);
  }

  @Autowired MockMvc mvc;
  @Autowired ModelConnectionStore store;
  @Autowired EncryptionService encryption;
  @Autowired UserStore users;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private ResultActions save(String role, String body) throws Exception {
    return mvc.perform(put("/api/admin/model-connections/" + role).contentType("application/json").content(body));
  }

  private static String input(String model, String url, String key) {
    return "{\"provider\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"" + url + "\",\"modelId\":\"" + model + "\""
        + (key == null ? "" : ",\"apiKey\":\"" + key + "\"") + "}";
  }

  private org.enrollcheck.core.store.OrgId org() {
    return users.findByEmail("alex@example.org").orElseThrow().orgId();
  }

  @Test
  void withNothingSavedEveryRoleUsesThePlatformDefault() throws Exception {
    store.delete(org(), ModelRole.REVIEWER);
    store.delete(org(), ModelRole.JUDGE);
    JsonNode all = json(mvc.perform(get("/api/admin/model-connections")).andExpect(status().isOk()));
    assertThat(all.path("platformDefault").has("provider")).isTrue();
    assertThat(all.path("roles")).hasSize(2).allSatisfy(r -> assertThat(r.path("connection").isNull()).isTrue());
  }

  @Test
  void aTestedConnectionIsSavedWithItsKeyEncryptedAndNeverReturned(CapturedOutput output) throws Exception {
    String key = "sk-test-" + UUID.randomUUID();
    JsonNode tested = json(mvc.perform(post("/api/admin/model-connections/test").contentType("application/json")
        .content("{\"role\":\"JUDGE\"," + input("judge-good", "https://models.example.org/v1", key).substring(1)))
        .andExpect(status().isOk()));
    assertThat(tested.path("ok").asBoolean()).isTrue();
    assertThat(tested.path("capabilities").path("toolCalling").asBoolean()).isTrue();

    var r = save("JUDGE", input("judge-good", "https://models.example.org/v1", key)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    JsonNode saved = Json.mapper().readTree(r);
    assertThat(saved.path("provider").asText()).isEqualTo("OPENAI_COMPATIBLE");
    assertThat(saved.path("modelId").asText()).isEqualTo("judge-good");
    assertThat(saved.path("keySet").asBoolean()).isTrue();
    assertThat(saved.path("capabilities").path("jsonSchemaOutput").asBoolean()).isTrue();
    String listed = mvc.perform(get("/api/admin/model-connections")).andReturn().getResponse().getContentAsString();

    // LM-07: stored only encrypted, bound to this organization and role; never in a response or a log line.
    var row = store.find(org(), ModelRole.JUDGE).orElseThrow();
    assertThat(row.encryptedKey()).startsWith("v1:").doesNotContain(key);
    assertThat(encryption.decrypt(row.encryptedKey(), OrgModelConnection.keyContext(org(), ModelRole.JUDGE)))
        .isEqualTo(key);
    assertThat(r + tested + listed + output.getAll()).doesNotContain(key);
    assertThat(ModelTestSupport.KEYS.get("judge-good")).as("the model itself received it").isEqualTo(key);

    // Saving again without a key keeps the saved one, for the same provider and base URL only.
    save("JUDGE", input("judge-better", "https://models.example.org/v1", null)).andExpect(status().isOk());
    assertThat(store.find(org(), ModelRole.JUDGE).orElseThrow().encryptedKey()).isEqualTo(row.encryptedKey());
    // LM-07: the saved key never goes to another server, by a test or a save.
    JsonNode moved = json(mvc.perform(post("/api/admin/model-connections/test").contentType("application/json")
        .content("{\"role\":\"JUDGE\"," + input("judge-moved", "https://other.example.org/v1", null).substring(1)))
        .andExpect(status().isBadRequest()));
    assertThat(moved.path("problems").toString()).contains("Enter the API key again");
    save("JUDGE", input("judge-moved", "https://other.example.org/v1", null)).andExpect(status().isBadRequest());
    assertThat(ModelTestSupport.calls("judge-moved")).as("nothing was sent to the new server").isZero();

    // Removing it returns the role to the platform default.
    mvc.perform(delete("/api/admin/model-connections/JUDGE")).andExpect(status().isNoContent());
    assertThat(store.find(org(), ModelRole.JUDGE)).isEmpty();
  }

  @Test
  void aModelWithoutToolCallingCannotBeSaved() throws Exception {
    JsonNode e = json(save("REVIEWER", input("no-tools-model", "https://models.example.org/v1", "sk-x"))
        .andExpect(status().isBadRequest()));
    assertThat(e.path("problems").toString()).contains("did not call a tool");
    assertThat(store.find(org(), ModelRole.REVIEWER).map(OrgModelConnection::modelId)).as("never stored")
        .isNotEqualTo(java.util.Optional.of("no-tools-model"));
  }

  @Test
  void onlyHttpsAndNoPrivateAddressesWithoutPlatformApproval() throws Exception {
    JsonNode http = json(mvc.perform(post("/api/admin/model-connections/test").contentType("application/json")
        .content("{\"role\":\"REVIEWER\"," + input("m", "http://models.example.org/v1", "k").substring(1))));
    assertThat(http.path("ok").asBoolean()).isFalse();
    assertThat(http.path("problems").get(0).asText()).isEqualTo("The base URL must start with https://.");
    int before = ModelTestSupport.calls("private-model");
    JsonNode e = json(save("REVIEWER", input("private-model", "https://sneaky.example.org/v1", "k"))
        .andExpect(status().isBadRequest()));
    assertThat(e.path("problems").get(0).asText()).contains("private network");
    assertThat(ModelTestSupport.calls("private-model")).as("nothing was sent there").isEqualTo(before);
  }

  /** LM-07, DR-07: a body that isn't JSON (here an unquoted key) is a 400, and the key goes into no log line. */
  @Test
  void aMalformedBodyIsRefusedWithoutLoggingIt(CapturedOutput output) throws Exception {
    String key = "skraw" + UUID.randomUUID().toString().replace("-", "");
    JsonNode e = json(save("REVIEWER", "{\"provider\":\"OPENAI_COMPATIBLE\",\"apiKey\": " + key + "}")
        .andExpect(status().isBadRequest()));
    assertThat(e.path("message").asText()).isEqualTo("The request body is not valid JSON.");
    assertThat(e.toString() + output.getAll()).doesNotContain(key);
  }

  /** LM-08: an Anthropic connection uses Anthropic's own address (its HTTP client follows redirects). */
  @Test
  void anAnthropicConnectionCannotNameABaseUrl() throws Exception {
    JsonNode e = json(save("REVIEWER", "{\"provider\":\"ANTHROPIC\",\"baseUrl\":\"https://models.example.org\","
        + "\"modelId\":\"m\",\"apiKey\":\"k\"}").andExpect(status().isBadRequest()));
    assertThat(e.path("problems").toString()).contains("Leave the base URL empty");
  }

  @Test
  void incompleteInputGetsPlainProblems() throws Exception {
    JsonNode e = json(save("REVIEWER", "{\"provider\":\"OPENAI_COMPATIBLE\"}").andExpect(status().isBadRequest()));
    assertThat(e.path("problems").toString()).contains("Enter the model ID.").contains("Enter the base URL");
    mvc.perform(put("/api/admin/model-connections/WRITER").contentType("application/json")
        .content(input("m", "https://models.example.org/v1", "k"))).andExpect(status().isNotFound());
  }

  @Test
  @WithOrgUser("dana@example.org")
  void staffCannotSeeOrChangeModelConnections() throws Exception {
    mvc.perform(get("/api/admin/model-connections")).andExpect(status().isForbidden());
    save("REVIEWER", input("m", "https://models.example.org/v1", "k")).andExpect(status().isForbidden());
  }

  /** LM-03: a review in this organization uses its Reviewer connection; the Judge keeps the platform default. */
  @Test
  void aReviewUsesTheOrganizationsOwnReviewerModel() throws Exception {
    String key = "sk-review-" + UUID.randomUUID();
    save("REVIEWER", input("org-reviewer-model", "https://models.example.org/v1", key)).andExpect(status().isOk());
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    String id = json(mvc.perform(multipart("/api/packets")
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown", Files.readAllBytes(form)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    String state;
    do {
      Thread.sleep(100);
      state = json(mvc.perform(get("/api/packets/" + id))).path("status").asText();
    } while (!List.of("NEEDS_APPROVAL", "DONE", "FAILED").contains(state) && Instant.now().isBefore(until));
    assertThat(state).isNotEqualTo("FAILED");

    JsonNode audit = json(mvc.perform(get("/api/packets/" + id + "/audit")).andExpect(status().isOk()));
    assertThat(audit.toString()).as("LM-07: no audit event holds the key").doesNotContain(key);
    int reviewer = 0;
    int judge = 0;
    for (JsonNode e : audit) {
      if (!e.path("eventType").asText().equals("LLM_REQUEST")) {
        continue;
      }
      String purpose = e.path("payload").path("purpose").asText();
      String model = e.path("payload").path("model").asText();
      if (purpose.startsWith("REVIEWER")) {
        reviewer++;
        assertThat(model).isEqualTo("org-reviewer-model");
        assertThat(e.path("payload").path("provider").asText()).isEqualTo("openai-compatible");
      } else if (purpose.equals("JUDGE")) {
        judge++;
        assertThat(model).as("the Judge falls back to the platform default").isNotEqualTo("org-reviewer-model");
      }
    }
    assertThat(reviewer).isPositive();
    assertThat(judge).isPositive();
    store.delete(org(), ModelRole.REVIEWER);
  }
}
