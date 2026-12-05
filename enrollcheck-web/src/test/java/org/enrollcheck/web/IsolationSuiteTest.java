package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.Set;
import java.util.TreeSet;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * TI-06 (first version, M1): users of two organizations, each trying every endpoint with the other's ids. Every
 * cross-organization attempt fails (404, or 403 for a role it doesn't have), lists show none of the other's rows, and
 * the suite fails when an endpoint is added without a case here (requirements TI-01..TI-05, PI-01, FR-16, LM-02).
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class IsolationSuiteTest {

  static final String SEED = "test-only-seed-password";

  /**
   * Every API endpoint and how this suite covers it. A new endpoint must be added here with a case below, or the
   * suite fails.
   */
  static final Set<String> COVERED = Set.of(
      // Not organization data: sign-in, and the installed plugins' shared regulations.
      "POST /api/auth/login", "POST /api/auth/logout", "GET /api/me", "GET /api/plugins/{pluginId}/passages/{chunkId}",
      // Lists: never show the other organization's rows.
      "GET /api/plugins", "GET /api/packets", "GET /api/approvals", "GET /api/outbox", "GET /api/admin/users",
      "GET /api/admin/plugins", "GET /api/platform/organizations",
      // One organization's own writes; tried below with the other's ids or checked for side effects.
      "POST /api/packets", "POST /api/admin/users", "PUT /api/admin/plugins/{pluginId}",
      "POST /api/platform/organizations",
      // By id: 404 for the other organization.
      "GET /api/packets/{packetId}", "GET /api/packets/{packetId}/events", "POST /api/packets/{packetId}/rerun",
      "GET /api/packets/{packetId}/audit", "GET /api/packets/{packetId}/documents/{documentId}",
      "GET /api/packets/{packetId}/documents/{documentId}/pages",
      "POST /api/packets/{packetId}/findings/{findingId}/dismiss",
      "POST /api/packets/{packetId}/findings/{findingId}/review", "POST /api/packets/{packetId}/reveals",
      "POST /api/approvals/{actionId}", "POST /api/admin/users/{userId}");

  @Autowired MockMvc mvc;
  @Autowired RequestMappingHandlerMapping mappings;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private MockHttpSession signIn(String email, String password) throws Exception {
    var s = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(s).contentType("application/json")
        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andExpect(status().isOk());
    return s;
  }

  private ResultActions postJson(MockHttpSession s, String path, String body) throws Exception {
    return mvc.perform(post(path).session(s).contentType("application/json").content(body));
  }

  private String upload(MockHttpSession s) throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    return json(mvc.perform(multipart("/api/packets").session(s)
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown", Files.readAllBytes(form)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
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

  /** A second organization with an Org admin (bea) and a Staff user (ben), made through the platform API. */
  private MockHttpSession[] secondOrganization() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    postJson(root, "/api/platform/organizations", """
        {"name":"Other organization","admin":{"name":"bea","email":"bea@other.example","password":"bea-password-12"}}
        """).andExpect(status().isCreated());
    var bea = signIn("bea@other.example", "bea-password-12");
    postJson(bea, "/api/admin/users",
        "{\"name\":\"ben\",\"email\":\"ben@other.example\",\"role\":\"STAFF\",\"password\":\"ben-password-12\"}")
        .andExpect(status().isCreated());
    return new MockHttpSession[] {bea, signIn("ben@other.example", "ben-password-12")};
  }

  @Test
  void everyEndpointIsCovered() {
    Set<String> endpoints = new TreeSet<>();
    mappings.getHandlerMethods().keySet().forEach(info -> info.getPatternValues().forEach(path -> {
      if (path.startsWith("/api")) {
        info.getMethodsCondition().getMethods().forEach(m -> endpoints.add(m + " " + path));
      }
    }));
    assertThat(endpoints).as("API endpoints without an isolation case").isSubsetOf(COVERED);
  }

  @Test
  void oneOrganizationNeverReachesAnothersData() throws Exception {
    var dana = signIn("dana@example.org", SEED);
    var alex = signIn("alex@example.org", SEED);
    var others = secondOrganization();
    var bea = others[0];
    var ben = others[1];

    // Organization A: a packet waiting for its document request to be approved.
    String a = upload(dana);
    JsonNode packet = await(dana, a, Set.of("NEEDS_APPROVAL"));
    String action = packet.get("actions").get(0).get("actionId").asText();

    // B can't see or touch it, and can't decide A's request (FR-16, TI-05).
    for (var g : new String[] {"/api/packets/" + a, "/api/packets/" + a + "/events", "/api/packets/" + a + "/audit",
        "/api/packets/" + a + "/documents/d1", "/api/packets/" + a + "/documents/d1/pages"}) {
      mvc.perform(get(g).session(ben)).andExpect(status().isNotFound());
    }
    postJson(ben, "/api/approvals/" + action, "{\"decision\":\"APPROVE\"}").andExpect(status().isNotFound());
    assertThat(json(mvc.perform(get("/api/packets").session(ben))).findValuesAsText("packetId")).doesNotContain(a);
    assertThat(json(mvc.perform(get("/api/approvals").session(ben))).findValuesAsText("actionId")).doesNotContain(action);
    assertThat(await(dana, a, Set.of("NEEDS_APPROVAL")).get("actions").get(0).get("status").asText())
        .as("A's request is still waiting").isEqualTo("PENDING_APPROVAL");

    // A approves its own request; the review finishes.
    postJson(alex, "/api/approvals/" + action, "{\"decision\":\"APPROVE\"}").andExpect(status().isOk());
    packet = await(dana, a, Set.of("DONE"));
    String finding = packet.get("findings").get(0).get("findingId").asText();

    // Marks, reveals, reruns and the outbox stay A's.
    postJson(ben, "/api/packets/" + a + "/findings/" + finding + "/dismiss", "{\"reason\":\"x\"}")
        .andExpect(status().isNotFound());
    postJson(ben, "/api/packets/" + a + "/findings/" + finding + "/review", "{}").andExpect(status().isNotFound());
    postJson(ben, "/api/packets/" + a + "/reveals", "{\"field\":\"f\",\"label\":\"l\"}")
        .andExpect(status().isNotFound());
    mvc.perform(post("/api/packets/" + a + "/rerun").session(ben)).andExpect(status().isNotFound());
    mvc.perform(get("/api/packets/" + a + "/documents/d1").session(ben)).andExpect(status().isNotFound());
    assertThat(json(mvc.perform(get("/api/outbox").session(dana))).findValuesAsText("actionId")).contains(action);
    assertThat(json(mvc.perform(get("/api/outbox").session(ben))).findValuesAsText("actionId")).doesNotContain(action);
    // A's own audit log is complete and names A's people only.
    assertThat(json(mvc.perform(get("/api/packets/" + a + "/audit").session(dana)).andExpect(status().isOk()))
        .findValuesAsText("user")).contains("alex").doesNotContain("ben", "bea");

    // Users: B's Org admin sees only B's users and can't change A's.
    JsonNode aUsers = json(mvc.perform(get("/api/admin/users").session(alex)));
    String danaId = null;
    for (JsonNode u : aUsers) {
      if (u.get("email").asText().equals("dana@example.org")) {
        danaId = u.get("userId").asText();
      }
    }
    assertThat(json(mvc.perform(get("/api/admin/users").session(bea))).findValuesAsText("email"))
        .containsExactlyInAnyOrder("bea@other.example", "ben@other.example");
    postJson(bea, "/api/admin/users/" + danaId, "{\"active\":false}").andExpect(status().isNotFound());
    signIn("dana@example.org", SEED);

    // Plugins (PI-01): B turning a domain off changes only B.
    mvc.perform(put("/api/admin/plugins/library-card").session(bea).contentType("application/json")
        .content("{\"enabled\":false}")).andExpect(status().isOk());
    assertThat(json(mvc.perform(get("/api/plugins").session(ben))).findValuesAsText("id")).doesNotContain("library-card");
    assertThat(json(mvc.perform(get("/api/plugins").session(dana))).findValuesAsText("id")).contains("library-card");
    JsonNode refused = json(mvc.perform(multipart("/api/packets").session(ben)
            .file(new MockMultipartFile("files", "a.md", "text/markdown", "x".getBytes()))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"R\",\"residency\":\"local\",\"email\":\"r@example.org\"}"))
        .andExpect(status().isBadRequest()));
    // UI copy says "checklist", never "domain" or "plugin" (DESIGN.md glossary).
    assertThat(refused.get("message").asText()).isEqualTo(
        "That checklist isn't turned on for your organization. Ask an Org admin to turn it on in Admin → Checklists.");
    assertThat(json(mvc.perform(get("/api/admin/plugins").session(alex))).toString())
        .contains("\"pluginId\":\"library-card\",\"displayName\":\"Library card application (example)\",\"enabled\":true");

    // Staff of either organization can't reach platform or admin screens (AC-04, TI-07 covered in AdminApiTest).
    mvc.perform(get("/api/platform/organizations").session(bea)).andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/users").session(ben)).andExpect(status().isForbidden());
  }

  /** LM-02: a new organization reviews a packet with no model setup, on the platform default. */
  @Test
  void aFreshOrganizationReviewsWithThePlatformDefault() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    postJson(root, "/api/platform/organizations", """
        {"name":"Fresh organization","admin":{"name":"fay","email":"fay@fresh.example","password":"fay-password-12"}}
        """).andExpect(status().isCreated());
    var fay = signIn("fay@fresh.example", "fay-password-12");
    String id = upload(fay);
    JsonNode p = await(fay, id, Set.of("NEEDS_APPROVAL", "DONE"));
    assertThat(p.get("findings")).isNotEmpty();
    JsonNode audit = json(mvc.perform(get("/api/packets/" + id + "/audit").session(fay)).andExpect(status().isOk()));
    // LM-09: every LLM call names its provider and model.
    for (JsonNode e : audit) {
      if (e.get("eventType").asText().equals("LLM_REQUEST")) {
        assertThat(e.get("payload").get("provider").asText()).isEqualTo("offline");
        assertThat(e.get("payload").get("model").asText()).isNotBlank();
      }
    }
  }
}
