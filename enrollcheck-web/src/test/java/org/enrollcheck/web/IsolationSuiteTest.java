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
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * TI-06 (first version, M1): users of two organizations, each trying every endpoint with the other's ids, in both
 * directions and as both Staff and Org admin. Every cross-organization attempt fails (404, or 403 for a role it doesn't
 * have), lists show none of the other's rows, and the suite fails when an endpoint is added without a case that
 * actually ran (requirements TI-01..TI-05, PI-01, FR-16, LM-02, LM-09).
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class IsolationSuiteTest {

  static final String SEED = "test-only-seed-password";

  /**
   * Every API endpoint, as "METHOD pattern". A new endpoint must be added here, and the main test must call it through
   * {@link #attempt}: the suite checks both that every mapped endpoint is listed and that every listed one ran.
   */
  static final Set<String> COVERED = Set.of(
      // Not organization data: sign-in, and the installed checklists with their shared regulations (TI-07).
      "POST /api/auth/login", "POST /api/auth/logout", "GET /api/me", "GET /api/platform/plugins",
      // Lists: never show the other organization's rows.
      "GET /api/plugins", "GET /api/packets", "GET /api/approvals", "GET /api/outbox", "GET /api/outbox/notices",
      "GET /api/admin/users", "GET /api/admin/usage", "GET /api/platform/usage",
      "GET /api/admin/plugins", "GET /api/platform/organizations", "GET /api/admin/knowledge",
      "GET /api/admin/knowledge/passages",
      // One organization's own writes; checked for where they land and what they leave alone.
      "POST /api/packets", "POST /api/admin/users", "PUT /api/admin/plugins/{pluginId}",
      "POST /api/platform/organizations", "POST /api/admin/knowledge",
      // By id: 404 for the other organization. A passage id may be an organization's own policy (KL-03), so the
      // passage endpoint is by id too (review finding 6).
      "GET /api/plugins/{pluginId}/passages/{chunkId}", "DELETE /api/admin/knowledge/{documentId}",
      "GET /api/packets/{packetId}", "GET /api/packets/{packetId}/events", "POST /api/packets/{packetId}/rerun",
      "GET /api/packets/{packetId}/audit", "GET /api/packets/{packetId}/documents/{documentId}",
      "GET /api/packets/{packetId}/documents/{documentId}/pages",
      "POST /api/packets/{packetId}/findings/{findingId}/dismiss",
      "POST /api/packets/{packetId}/findings/{findingId}/review", "POST /api/packets/{packetId}/reveals",
      "POST /api/approvals/{actionId}", "POST /api/admin/users/{userId}",
      // Model connections (LM-03, LM-09): each organization sees and changes only its own.
      "GET /api/admin/model-connections", "POST /api/admin/model-connections/test",
      "PUT /api/admin/model-connections/{role}", "DELETE /api/admin/model-connections/{role}",
      // Settings (M5, DR-17): each organization reads and saves only its own; Org admin only.
      "GET /api/admin/settings", "PUT /api/admin/settings",
      // Organization requirements (KL-04, KL-05): each organization sees, cites and undoes only its own changes.
      "GET /api/admin/requirements", "POST /api/admin/requirements", "DELETE /api/admin/requirements/{overrideId}",
      // Deleting an organization (DR-16): platform admins only, by exact name; the other organizations stay whole.
      "POST /api/platform/organizations/delete", "GET /api/platform/organizations/deletions",
      "GET /api/platform/organizations/deletions/{jobId}", "POST /api/platform/organizations/deletions/{jobId}/retry");

  @Autowired MockMvc mvc;
  @Autowired org.enrollcheck.core.notify.Notifier notifier;
  // The app's own controllers (Actuator adds a second mapping for its endpoints).
  @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping mappings;

  /** The endpoints the main test called through {@link #attempt}. */
  private final Set<String> tried = new TreeSet<>();

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  /** Calls one endpoint, named by its mapping, and records that the suite covered it. */
  private ResultActions attempt(String endpoint, MockHttpSession s, AbstractMockHttpServletRequestBuilder<?> request)
      throws Exception {
    assertThat(COVERED).as("listed endpoint").contains(endpoint);
    tried.add(endpoint);
    return mvc.perform(s == null ? request : request.session(s));
  }

  private ResultActions attemptJson(String endpoint, MockHttpSession s, AbstractMockHttpServletRequestBuilder<?> request,
      String body) throws Exception {
    return attempt(endpoint, s, request.contentType("application/json").content(body));
  }

  private MockHttpSession signIn(String email, String password) throws Exception {
    var s = new MockHttpSession();
    attemptJson("POST /api/auth/login", s, post("/api/auth/login"),
        "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}").andExpect(status().isOk());
    return s;
  }

  private String upload(MockHttpSession s) throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    return json(attempt("POST /api/packets", s, multipart("/api/packets")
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

  private String userId(MockHttpSession admin, String email) throws Exception {
    for (JsonNode u : json(attempt("GET /api/admin/users", admin, get("/api/admin/users")))) {
      if (u.get("email").asText().equals(email)) {
        return u.get("userId").asText();
      }
    }
    throw new AssertionError("no user " + email);
  }

  /** Every by-id packet endpoint, called by a user of another organization: all 404, nothing changes. */
  private void cannotReachPacket(MockHttpSession other, String packetId, String findingId) throws Exception {
    String p = "/api/packets/" + packetId;
    attempt("GET /api/packets/{packetId}", other, get(p)).andExpect(status().isNotFound());
    attempt("GET /api/packets/{packetId}/events", other, get(p + "/events")).andExpect(status().isNotFound());
    attempt("GET /api/packets/{packetId}/audit", other, get(p + "/audit")).andExpect(status().isNotFound());
    attempt("GET /api/packets/{packetId}/documents/{documentId}", other, get(p + "/documents/d1"))
        .andExpect(status().isNotFound());
    attempt("GET /api/packets/{packetId}/documents/{documentId}/pages", other, get(p + "/documents/d1/pages"))
        .andExpect(status().isNotFound());
    attemptJson("POST /api/packets/{packetId}/findings/{findingId}/dismiss", other,
        post(p + "/findings/" + findingId + "/dismiss"), "{\"reason\":\"x\"}").andExpect(status().isNotFound());
    attemptJson("POST /api/packets/{packetId}/findings/{findingId}/review", other,
        post(p + "/findings/" + findingId + "/review"), "{}").andExpect(status().isNotFound());
    attemptJson("POST /api/packets/{packetId}/reveals", other, post(p + "/reveals"),
        "{\"field\":\"f\",\"label\":\"l\"}").andExpect(status().isNotFound());
    attempt("POST /api/packets/{packetId}/rerun", other, post(p + "/rerun")).andExpect(status().isNotFound());
    assertThat(json(attempt("GET /api/packets", other, get("/api/packets"))).findValuesAsText("packetId"))
        .doesNotContain(packetId);
  }

  /** The other organization can't decide or see a waiting request (FR-16, TI-05). */
  private void cannotDecide(MockHttpSession other, String actionId) throws Exception {
    attemptJson("POST /api/approvals/{actionId}", other, post("/api/approvals/" + actionId),
        "{\"decision\":\"APPROVE\"}").andExpect(status().isNotFound());
    assertThat(json(attempt("GET /api/approvals", other, get("/api/approvals"))).findValuesAsText("actionId"))
        .doesNotContain(actionId);
  }

  /** A packet of {@code owner}'s organization whose document request was approved by {@code approver}. */
  private record Reviewed(String packetId, String actionId, String findingId) {}

  private Reviewed reviewedPacket(MockHttpSession owner, MockHttpSession approver, List<MockHttpSession> others)
      throws Exception {
    String id = upload(owner);
    JsonNode waiting = await(owner, id, Set.of("NEEDS_APPROVAL"));
    String action = waiting.get("actions").get(0).get("actionId").asText();
    for (var other : others) {
      cannotDecide(other, action);
    }
    assertThat(await(owner, id, Set.of("NEEDS_APPROVAL")).get("actions").get(0).get("status").asText())
        .as("the request is still waiting").isEqualTo("PENDING_APPROVAL");
    attemptJson("POST /api/approvals/{actionId}", approver, post("/api/approvals/" + action),
        "{\"decision\":\"APPROVE\"}").andExpect(status().isOk());
    JsonNode done = await(owner, id, Set.of("DONE"));
    return new Reviewed(id, action, done.get("findings").get(0).get("findingId").asText());
  }

  /** Uploads one policy for library-card and waits until it is READY; answers its first passage's chunkId. */
  private String policy(MockHttpSession admin, String text) throws Exception {
    String id = json(attempt("POST /api/admin/knowledge", admin, multipart("/api/admin/knowledge")
            .file(new MockMultipartFile("files", "rules.md", "text/markdown", text.getBytes()))
            .param("pluginId", "library-card"))
        .andExpect(status().isAccepted())).get(0).get("documentId").asText();
    Instant until = Instant.now().plus(Duration.ofSeconds(20));
    while (Instant.now().isBefore(until)) {
      for (JsonNode d : json(attempt("GET /api/admin/knowledge", admin, get("/api/admin/knowledge")))) {
        if (d.get("documentId").asText().equals(id) && d.get("status").asText().equals("READY")) {
          return json(attempt("GET /api/admin/knowledge/passages", admin,
              get("/api/admin/knowledge/passages").param("pluginId", "library-card"))).findValuesAsText("chunkId")
              .stream().filter(c -> c.contains(id)).findFirst().orElseThrow();
        }
      }
      Thread.sleep(50);
    }
    throw new AssertionError("policy " + id + " did not become READY");
  }

  private static String documentOf(String chunkId) {
    return chunkId.substring("policy:".length(), chunkId.indexOf('#'));
  }

  /**
   * KL-01..KL-03, TI-04 (review finding 6): {@code others} (the other organization's Org admin and Staff) can't see,
   * read or remove {@code owner}'s policy; the owner's own Staff can read its passage.
   */
  private void cannotReachPolicy(MockHttpSession ownerAdmin, MockHttpSession ownerStaff, String chunk,
      MockHttpSession otherAdmin, MockHttpSession otherStaff) throws Exception {
    String doc = documentOf(chunk);
    assertThat(json(attempt("GET /api/admin/knowledge", otherAdmin, get("/api/admin/knowledge")))
        .findValuesAsText("documentId")).doesNotContain(doc);
    assertThat(json(attempt("GET /api/admin/knowledge/passages", otherAdmin,
        get("/api/admin/knowledge/passages").param("pluginId", "library-card"))).findValuesAsText("chunkId"))
        .doesNotContain(chunk);
    attempt("DELETE /api/admin/knowledge/{documentId}", otherAdmin, delete("/api/admin/knowledge/" + doc))
        .andExpect(status().isNotFound());
    String passage = "/api/plugins/{pluginId}/passages/{chunkId}";
    String unknown = "This checklist has no rule passage " + chunk + ".";
    for (var other : List.of(otherAdmin, otherStaff)) {
      assertThat(json(attempt("GET " + passage, other, get(passage, "library-card", chunk)).andExpect(status().isNotFound()))
          .get("message").asText()).isEqualTo(unknown);
    }
    attempt("GET " + passage, ownerStaff, get(passage, "library-card", chunk)).andExpect(status().isOk());
    assertThat(json(attempt("GET /api/admin/knowledge", ownerAdmin, get("/api/admin/knowledge")))
        .findValuesAsText("documentId")).as("still there after the other's delete").contains(doc);
  }

  /** Staff and the platform admin never reach an organization's knowledge screens (AC-04, TI-07). */
  private void cannotManageKnowledge(MockHttpSession s) throws Exception {
    attempt("GET /api/admin/knowledge", s, get("/api/admin/knowledge")).andExpect(status().isForbidden());
    attempt("GET /api/admin/knowledge/passages", s, get("/api/admin/knowledge/passages").param("pluginId",
        "library-card")).andExpect(status().isForbidden());
    attempt("POST /api/admin/knowledge", s, multipart("/api/admin/knowledge")
        .file(new MockMultipartFile("files", "x.md", "text/markdown", "x".getBytes())).param("pluginId", "library-card"))
        .andExpect(status().isForbidden());
    attempt("DELETE /api/admin/knowledge/{documentId}", s,
        delete("/api/admin/knowledge/00000000-0000-0000-0000-000000000001")).andExpect(status().isForbidden());
  }

  /** Staff and the platform admin never reach an organization's requirement changes (AC-04, TI-07). */
  private void cannotManageRequirements(MockHttpSession s) throws Exception {
    attempt("GET /api/admin/requirements", s, get("/api/admin/requirements")).andExpect(status().isForbidden());
    attemptJson("POST /api/admin/requirements", s, post("/api/admin/requirements"),
        "{\"type\":\"ADD\",\"pluginId\":\"library-card\"}").andExpect(status().isForbidden());
    attempt("DELETE /api/admin/requirements/{overrideId}", s,
        delete("/api/admin/requirements/00000000-0000-0000-0000-000000000001")).andExpect(status().isForbidden());
  }

  /** All mapped API endpoints; a mapping without an HTTP method counts as "ANY", which is never listed. */
  private Set<String> endpoints() {
    Set<String> out = new TreeSet<>();
    mappings.getHandlerMethods().keySet().forEach(info -> info.getPatternValues().forEach(path -> {
      if (path.startsWith("/api")) {
        var methods = info.getMethodsCondition().getMethods();
        if (methods.isEmpty()) {
          out.add("ANY " + path);
        }
        methods.forEach(m -> out.add(m + " " + path));
      }
    }));
    return out;
  }

  @Test
  void everyEndpointIsListed() {
    assertThat(endpoints()).as("API endpoints without an isolation case (or without an HTTP method)")
        .isSubsetOf(COVERED);
  }

  @Test
  void oneOrganizationNeverReachesAnothersData() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    var dana = signIn("dana@example.org", SEED);
    var alex = signIn("alex@example.org", SEED);
    List<String> aUsersBefore = json(attempt("GET /api/admin/users", alex, get("/api/admin/users")))
        .findValuesAsText("email");

    // Organization B, made through the platform API, with an Org admin (bea) and a Staff user (ben).
    attemptJson("POST /api/platform/organizations", root, post("/api/platform/organizations"), """
        {"name":"Other organization","admin":{"name":"bea","email":"bea@other.example","password":"bea-password-12"}}
        """).andExpect(status().isCreated());
    var bea = signIn("bea@other.example", "bea-password-12");
    attemptJson("POST /api/admin/users", bea, post("/api/admin/users"),
        "{\"name\":\"ben\",\"email\":\"ben@other.example\",\"role\":\"STAFF\",\"password\":\"ben-password-12\"}")
        .andExpect(status().isCreated());
    var ben = signIn("ben@other.example", "ben-password-12");
    assertThat(json(attempt("GET /api/platform/organizations", root, get("/api/platform/organizations")))
        .findValuesAsText("name")).contains("Test organization", "Other organization");

    // Creating B and its users left A's users alone, and each person's organization is their own.
    assertThat(json(attempt("GET /api/admin/users", alex, get("/api/admin/users"))).findValuesAsText("email"))
        .containsExactlyInAnyOrderElementsOf(aUsersBefore);
    assertThat(json(attempt("GET /api/admin/users", bea, get("/api/admin/users"))).findValuesAsText("email"))
        .containsExactlyInAnyOrder("bea@other.example", "ben@other.example");
    String aOrg = json(attempt("GET /api/me", dana, get("/api/me"))).get("organization").get("orgId").asText();
    String bOrg = json(attempt("GET /api/me", ben, get("/api/me"))).get("organization").get("orgId").asText();
    assertThat(bOrg).isNotEqualTo(aOrg);

    // LM-03, LM-09: A connects its own Reviewer model (a keyless server); B sees and changes only its own.
    String connection = "{\"provider\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"https://models.example.org/v1\","
        + "\"modelId\":\"iso-a-model\"}";
    attemptJson("PUT /api/admin/model-connections/{role}", alex, put("/api/admin/model-connections/REVIEWER"),
        connection).andExpect(status().isOk());
    assertThat(json(attempt("GET /api/admin/model-connections", bea, get("/api/admin/model-connections")))
        .findValuesAsText("modelId")).as("B sees no connection of A's").doesNotContain("iso-a-model");
    attemptJson("POST /api/admin/model-connections/test", bea, post("/api/admin/model-connections/test"),
        "{\"role\":\"REVIEWER\"," + connection.substring(1)).andExpect(status().isOk());
    attempt("DELETE /api/admin/model-connections/{role}", bea, delete("/api/admin/model-connections/REVIEWER"))
        .andExpect(status().isNoContent());
    assertThat(json(mvc.perform(get("/api/admin/model-connections").session(alex))).findValuesAsText("modelId"))
        .as("B's delete removed nothing of A's").contains("iso-a-model");
    attempt("GET /api/admin/model-connections", dana, get("/api/admin/model-connections"))
        .andExpect(status().isForbidden());

    // Each organization has a reviewed packet; the other organization's Staff and Org admin can't decide its
    // request while it waits, nor reach it afterwards, in either direction.
    Reviewed a = reviewedPacket(dana, alex, List.of(ben, bea));
    Reviewed b = reviewedPacket(ben, bea, List.of(dana, alex));
    // LM-09: A's review went to A's model only; B's review never touched it.
    assertThat(llmModels(dana, a.packetId())).contains("iso-a-model");
    assertThat(llmModels(ben, b.packetId())).isNotEmpty().doesNotContain("iso-a-model");
    for (var other : List.of(ben, bea)) {
      cannotReachPacket(other, a.packetId(), a.findingId());
    }
    for (var other : List.of(dana, alex)) {
      cannotReachPacket(other, b.packetId(), b.findingId());
    }

    // The outbox stays each organization's own.
    assertThat(json(attempt("GET /api/outbox", dana, get("/api/outbox"))).findValuesAsText("actionId"))
        .contains(a.actionId()).doesNotContain(b.actionId());
    assertThat(json(attempt("GET /api/outbox", ben, get("/api/outbox"))).findValuesAsText("actionId"))
        .contains(b.actionId()).doesNotContain(a.actionId());
    // DR-15: each Org admin's usage counts only their organization; B reviewed exactly one packet in this test.
    JsonNode bUsage = json(attempt("GET /api/admin/usage", bea, get("/api/admin/usage")));
    assertThat(bUsage.get(0).get("reviews").asLong()).isEqualTo(1);
    attempt("GET /api/admin/usage", ben, get("/api/admin/usage")).andExpect(status().isForbidden());
    // Usage across organizations is the platform admin's only (TI-07); an Org admin is refused.
    attempt("GET /api/platform/usage", bea, get("/api/platform/usage")).andExpect(status().isForbidden());
    assertThat(json(attempt("GET /api/platform/usage", root, get("/api/platform/usage"))).findValuesAsText("name"))
        .contains("Test organization", "Other organization");

    // System notices (DR-10) too: each organization lists only its own (review finding 14).
    notifier.send(new org.enrollcheck.core.notify.Notice(org.enrollcheck.core.store.OrgId.of(aOrg),
        "escalation:" + a.actionId(), "escalation", List.of("alex@example.org"), "A notice", "Open Approvals.",
        a.packetId()));
    assertThat(json(attempt("GET /api/outbox/notices", dana, get("/api/outbox/notices"))).findValuesAsText("packetId"))
        .contains(a.packetId());
    assertThat(json(attempt("GET /api/outbox/notices", ben, get("/api/outbox/notices"))).findValuesAsText("packetId"))
        .doesNotContain(a.packetId());

    // Each audit log names its own people only, and records the decider's account id (FR-16).
    JsonNode aAudit = json(mvc.perform(get("/api/packets/" + a.packetId() + "/audit").session(dana))
        .andExpect(status().isOk()));
    assertThat(aAudit.findValuesAsText("user")).contains("alex").doesNotContain("ben", "bea");
    String alexId = userId(alex, "alex@example.org");
    assertThat(decidedById(aAudit, a.actionId())).isEqualTo(alexId);
    JsonNode bAudit = json(mvc.perform(get("/api/packets/" + b.packetId() + "/audit").session(ben))
        .andExpect(status().isOk()));
    assertThat(bAudit.findValuesAsText("user")).contains("bea").doesNotContain("alex", "dana");
    assertThat(decidedById(bAudit, b.actionId())).isEqualTo(userId(bea, "bea@other.example"));

    // Users: neither Org admin can change the other's users.
    attemptJson("POST /api/admin/users/{userId}", bea, post("/api/admin/users/" + userId(alex, "dana@example.org")),
        "{\"active\":false}").andExpect(status().isNotFound());
    attemptJson("POST /api/admin/users/{userId}", alex, post("/api/admin/users/" + userId(bea, "ben@other.example")),
        "{\"active\":false}").andExpect(status().isNotFound());
    signIn("dana@example.org", SEED);
    signIn("ben@other.example", "ben-password-12");

    settingsStayInTheirOrganization(alex, dana, bea, ben, root);

    // Organization knowledge (KL-01..KL-03, review finding 6): each organization's policies stay its own.
    String aPolicy = policy(alex, "# A rules\nProof of a local address carries a stamp.");
    String bPolicy = policy(bea, "# B rules\nProof of a local address is witnessed.");
    cannotReachPolicy(alex, dana, aPolicy, bea, ben);
    cannotReachPolicy(bea, ben, bPolicy, alex, dana);
    for (var s : List.of(dana, ben, root)) {
      cannotManageKnowledge(s);
    }

    // Organization requirements (KL-04, KL-05): A's change cites A's policy; B can't see it, undo it or cite A's policy.
    String aChange = json(attemptJson("POST /api/admin/requirements", alex, post("/api/admin/requirements"),
        "{\"type\":\"ADD\",\"pluginId\":\"library-card\",\"description\":\"A second proof of address\","
            + "\"documentType\":\"proof_of_address\",\"policyChunkId\":\"" + aPolicy + "\"}")
        .andExpect(status().isCreated())).get("overrideId").asText();
    assertThat(json(attempt("GET /api/admin/requirements", bea, get("/api/admin/requirements")))
        .findValuesAsText("overrideId")).doesNotContain(aChange);
    assertThat(json(attempt("DELETE /api/admin/requirements/{overrideId}", bea,
        delete("/api/admin/requirements/" + aChange)).andExpect(status().isNotFound())).get("message").asText())
        .isEqualTo("There is no such requirement change.");
    assertThat(json(attemptJson("POST /api/admin/requirements", bea, post("/api/admin/requirements"),
        "{\"type\":\"ADD\",\"pluginId\":\"library-card\",\"description\":\"Cites the other's policy\","
            + "\"documentType\":\"proof_of_address\",\"policyChunkId\":\"" + aPolicy + "\"}")
        .andExpect(status().isBadRequest())).get("message").asText()).isEqualTo("Choose one of your policy passages.");
    assertThat(json(mvc.perform(get("/api/admin/requirements").session(bea))).findValuesAsText("requirementId"))
        .as("B's refused change left nothing").doesNotContain("ORG-1");
    assertThat(json(mvc.perform(get("/api/admin/requirements").session(alex))).findValuesAsText("overrideId"))
        .as("still there after B's delete").contains(aChange);
    for (var s : List.of(dana, ben, root)) {
      cannotManageRequirements(s);
    }
    // The platform admin sees installed checklists and shared regulations only: no organization's counts (TI-07).
    JsonNode platformPlugins = json(attempt("GET /api/platform/plugins", root, get("/api/platform/plugins"))
        .andExpect(status().isOk()));
    for (JsonNode p : platformPlugins) {
      List<String> fields = new ArrayList<>();
      p.fieldNames().forEachRemaining(fields::add);
      assertThat(fields).containsExactlyInAnyOrder("pluginId", "displayName", "version", "sharedPassageCount",
          "ingest");
    }
    attempt("GET /api/platform/plugins", bea, get("/api/platform/plugins")).andExpect(status().isForbidden());

    // Shared regulations are not organization data: the same answer for both organizations.
    int aPassage = attempt("GET /api/plugins/{pluginId}/passages/{chunkId}", dana,
        get("/api/plugins/library-card/passages/no-such-chunk")).andReturn().getResponse().getStatus();
    int bPassage = attempt("GET /api/plugins/{pluginId}/passages/{chunkId}", ben,
        get("/api/plugins/library-card/passages/no-such-chunk")).andReturn().getResponse().getStatus();
    assertThat(aPassage).isEqualTo(bPassage).isEqualTo(404);

    // Plugins (PI-01): B turning a checklist off changes only B.
    attemptJson("PUT /api/admin/plugins/{pluginId}", bea, put("/api/admin/plugins/library-card"),
        "{\"enabled\":false}").andExpect(status().isOk());
    assertThat(json(attempt("GET /api/plugins", ben, get("/api/plugins"))).findValuesAsText("id"))
        .doesNotContain("library-card");
    assertThat(json(attempt("GET /api/plugins", dana, get("/api/plugins"))).findValuesAsText("id"))
        .contains("library-card");
    JsonNode refused = json(attempt("POST /api/packets", ben, multipart("/api/packets")
            .file(new MockMultipartFile("files", "a.md", "text/markdown", "x".getBytes()))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"R\",\"residency\":\"local\",\"email\":\"r@example.org\"}"))
        .andExpect(status().isBadRequest()));
    // UI copy says "checklist", never "domain" or "plugin" (DESIGN.md glossary).
    assertThat(refused.get("message").asText()).isEqualTo(
        "That checklist isn't turned on for your organization. Ask an Org admin to turn it on in Admin → Checklists.");
    // ...and B can't add knowledge for a checklist it turned off.
    assertThat(json(attempt("POST /api/admin/knowledge", bea, multipart("/api/admin/knowledge")
            .file(new MockMultipartFile("files", "x.md", "text/markdown", "x".getBytes())).param("pluginId", "library-card"))
        .andExpect(status().isBadRequest())).get("message").asText()).isEqualTo(refused.get("message").asText());
    assertThat(json(attempt("GET /api/admin/plugins", alex, get("/api/admin/plugins"))).toString())
        .contains("\"pluginId\":\"library-card\",\"displayName\":\"Library card application (example)\",\"enabled\":true");
    assertThat(json(attempt("GET /api/admin/plugins", bea, get("/api/admin/plugins"))).toString())
        .contains("\"pluginId\":\"library-card\",\"displayName\":\"Library card application (example)\",\"enabled\":false");

    // Staff of either organization can't reach platform or admin screens (AC-04, TI-07 covered in AdminApiTest).
    attempt("GET /api/platform/organizations", bea, get("/api/platform/organizations"))
        .andExpect(status().isForbidden());
    attempt("GET /api/admin/users", ben, get("/api/admin/users")).andExpect(status().isForbidden());
    attempt("GET /api/admin/users", dana, get("/api/admin/users")).andExpect(status().isForbidden());

    // DR-16: deleting an organization is the platform admin's only; Org admins and Staff of both are refused.
    for (var s : List.of(alex, dana, bea, ben)) {
      attemptJson("POST /api/platform/organizations/delete", s, post("/api/platform/organizations/delete"),
          "{\"organizationName\":\"Other organization\"}").andExpect(status().isForbidden());
      attempt("GET /api/platform/organizations/deletions", s, get("/api/platform/organizations/deletions"))
          .andExpect(status().isForbidden());
      attempt("GET /api/platform/organizations/deletions/{jobId}", s,
          get("/api/platform/organizations/deletions/" + java.util.UUID.randomUUID())).andExpect(status().isForbidden());
      attempt("POST /api/platform/organizations/deletions/{jobId}/retry", s,
          post("/api/platform/organizations/deletions/" + java.util.UUID.randomUUID() + "/retry"))
          .andExpect(status().isForbidden());
    }
    // The platform admin deletes a third organization; A's and B's packets, users and sessions stay.
    attemptJson("POST /api/platform/organizations", root, post("/api/platform/organizations"), """
        {"name":"Third organization","admin":{"name":"cy","email":"cy@third.example","password":"cy-password-123"}}
        """).andExpect(status().isCreated());
    String jobId = json(attemptJson("POST /api/platform/organizations/delete", root,
        post("/api/platform/organizations/delete"), "{\"organizationName\":\"Third organization\"}")
        .andExpect(status().isAccepted())).get("jobId").asText();
    Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
    String state = "";
    while (!state.equals("DONE") && Instant.now().isBefore(deadline)) {
      state = json(attempt("GET /api/platform/organizations/deletions/{jobId}", root,
          get("/api/platform/organizations/deletions/" + jobId)).andExpect(status().isOk())).get("state").asText();
      Thread.sleep(50);
    }
    assertThat(state).isEqualTo("DONE");
    assertThat(json(attempt("GET /api/platform/organizations/deletions", root,
        get("/api/platform/organizations/deletions"))).toString()).contains(jobId).doesNotContain("Third organization",
        "cy@third.example");
    attempt("POST /api/platform/organizations/deletions/{jobId}/retry", root,
        post("/api/platform/organizations/deletions/" + jobId + "/retry")).andExpect(status().isConflict());
    assertThat(json(mvc.perform(get("/api/platform/organizations").session(root))).findValuesAsText("name"))
        .contains("Test organization", "Other organization").doesNotContain("Third organization");
    assertThat(json(mvc.perform(get("/api/packets").session(dana))).findValuesAsText("packetId"))
        .contains(a.packetId());
    assertThat(json(mvc.perform(get("/api/packets").session(ben))).findValuesAsText("packetId"))
        .contains(b.packetId());

    // Signing out ends only that person's session.
    attempt("POST /api/auth/logout", ben, post("/api/auth/logout")).andExpect(status().is2xxSuccessful());
    mvc.perform(get("/api/me").session(ben)).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/me").session(dana)).andExpect(status().isOk());

    // TI-06: every listed endpoint really ran in this test, not only appeared in the list.
    assertThat(tried).as("listed endpoints the suite never called").containsExactlyInAnyOrderElementsOf(COVERED);
  }

  /**
   * M5 Settings, DR-17 (line S): B's Org admin saves B's settings; A's settings and zone don't change, each /api/me
   * shows its own organization's zone, and Staff and the platform admin can't read or save settings (AC-04, TI-07).
   */
  private void settingsStayInTheirOrganization(MockHttpSession alex, MockHttpSession dana, MockHttpSession bea,
      MockHttpSession ben, MockHttpSession root) throws Exception {
    JsonNode aBefore = json(attempt("GET /api/admin/settings", alex, get("/api/admin/settings"))
        .andExpect(status().isOk()));
    String bSettings = "{\"organizationName\":\"Other organization\",\"emailSenderName\":\"B front desk\","
        + "\"escalationContact\":{\"name\":\"Bea\",\"email\":\"bea@other.example\"},"
        + "\"timeZone\":\"America/Los_Angeles\"}";
    attemptJson("PUT /api/admin/settings", bea, put("/api/admin/settings"), bSettings).andExpect(status().isOk());
    assertThat(json(attempt("GET /api/admin/settings", bea, get("/api/admin/settings"))).get("emailSenderName")
        .asText()).isEqualTo("B front desk");
    assertThat(json(attempt("GET /api/admin/settings", alex, get("/api/admin/settings")))).as("A unchanged")
        .isEqualTo(aBefore);
    assertThat(json(attempt("GET /api/me", ben, get("/api/me"))).get("organization").get("timeZone").asText())
        .isEqualTo("America/Los_Angeles");
    assertThat(json(attempt("GET /api/me", dana, get("/api/me"))).get("organization").get("timeZone").asText())
        .isEqualTo(aBefore.get("timeZone").asText());
    for (var s : List.of(dana, ben, root)) {
      attempt("GET /api/admin/settings", s, get("/api/admin/settings")).andExpect(status().isForbidden());
      attemptJson("PUT /api/admin/settings", s, put("/api/admin/settings"), bSettings)
          .andExpect(status().isForbidden());
    }
  }

  /** The model of every LLM call in the packet's audit log. */
  private List<String> llmModels(MockHttpSession s, String packetId) throws Exception {
    List<String> out = new ArrayList<>();
    for (JsonNode e : json(mvc.perform(get("/api/packets/" + packetId + "/audit").session(s)))) {
      if (e.get("eventType").asText().equals("LLM_REQUEST")) {
        out.add(e.get("payload").get("model").asText());
      }
    }
    return out;
  }

  private static String decidedById(JsonNode audit, String actionId) {
    List<String> ids = new ArrayList<>();
    for (JsonNode e : audit) {
      if (e.get("eventType").asText().equals("APPROVAL_DECIDED")
          && e.get("payload").get("actionId").asText().equals(actionId)) {
        ids.add(e.get("payload").path("decidedById").asText(null));
      }
    }
    assertThat(ids).as("one APPROVAL_DECIDED for " + actionId).hasSize(1);
    return ids.get(0);
  }

  /** LM-02: a new organization reviews a packet with no model setup, on the platform default. */
  @Test
  void aFreshOrganizationReviewsWithThePlatformDefault() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    attemptJson("POST /api/platform/organizations", root, post("/api/platform/organizations"), """
        {"name":"Fresh organization","admin":{"name":"fay","email":"fay@fresh.example","password":"fay-password-12"}}
        """).andExpect(status().isCreated());
    var fay = signIn("fay@fresh.example", "fay-password-12");
    String id = upload(fay);
    JsonNode p = await(fay, id, Set.of("NEEDS_APPROVAL", "DONE"));
    assertThat(p.get("findings")).isNotEmpty();
    JsonNode audit = json(mvc.perform(get("/api/packets/" + id + "/audit").session(fay)).andExpect(status().isOk()));
    // LM-09: every LLM call names its provider and model, and there is at least one.
    int calls = 0;
    for (JsonNode e : audit) {
      if (e.get("eventType").asText().equals("LLM_REQUEST")) {
        calls++;
        assertThat(e.get("payload").get("provider").asText()).isEqualTo("offline");
        assertThat(e.get("payload").get("model").asText()).isNotBlank();
      }
    }
    assertThat(calls).as("LLM_REQUEST events").isPositive();
  }
}
