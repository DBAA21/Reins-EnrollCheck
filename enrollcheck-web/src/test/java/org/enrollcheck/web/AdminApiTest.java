package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** AC-03, AC-04, TI-07: platform admins create organizations; Org admins manage only their own users; roles hold. */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class AdminApiTest {

  static final String SEED = "test-only-seed-password";

  @Autowired MockMvc mvc;
  // The app's own controllers (Actuator adds a second mapping for its endpoints).
  @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping mappings;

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

  private MockHttpSession platformAdmin() throws Exception {
    return signIn("platform-admin@example.org", "test-only-platform-admin");
  }

  @Test
  void platformAdminCreatesOrgWithFirstAdmin() throws Exception {
    var root = platformAdmin();
    JsonNode org = json(postJson(root, "/api/platform/organizations", """
        {"name":"Second center","admin":{"name":"Robin","email":"robin@second.example","password":"robin-password-1"}}
        """).andExpect(status().isCreated()));
    assertThat(org.get("name").asText()).isEqualTo("Second center");
    assertThat(org.get("userCount").asInt()).isEqualTo(1);
    assertThat(org.get("enabledPluginIds").toString()).contains("library-card", "daycare-ma", "onboarding-ma");
    JsonNode list = json(mvc.perform(get("/api/platform/organizations").session(root)).andExpect(status().isOk()));
    assertThat(list.findValuesAsText("name")).contains("Test organization", "Second center");

    // The new Org admin signs in and sees only their own organization's users.
    var robin = signIn("robin@second.example", "robin-password-1");
    JsonNode users = json(mvc.perform(get("/api/admin/users").session(robin)).andExpect(status().isOk()));
    assertThat(users.findValuesAsText("email")).containsExactly("robin@second.example");

    postJson(root, "/api/platform/organizations", """
        {"name":"second CENTER","admin":{"name":"X","email":"x@second.example","password":"another-password"}}
        """).andExpect(status().isConflict());
    JsonNode bad = json(postJson(root, "/api/platform/organizations", "{\"name\":\"\",\"admin\":{}}")
        .andExpect(status().isBadRequest()));
    assertThat(bad.get("problems")).hasSize(4);
  }

  @Test
  void orgAdminCreatesAndChangesUsersInOwnOrgOnly() throws Exception {
    var alex = signIn("alex@example.org", SEED);
    JsonNode created = json(postJson(alex, "/api/admin/users",
        "{\"name\":\"Sam\",\"email\":\"sam@example.org\",\"role\":\"STAFF\",\"password\":\"sam-password-12\"}")
        .andExpect(status().isCreated()));
    assertThat(created.get("role").asText()).isEqualTo("STAFF");
    assertThat(created.get("active").asBoolean()).isTrue();
    assertThat(created.has("lastSignInAt")).isTrue();
    signIn("sam@example.org", "sam-password-12");

    JsonNode changed = json(postJson(alex, "/api/admin/users/" + created.get("userId").asText(),
        "{\"role\":\"ORG_ADMIN\",\"name\":\"Sam Lee\"}").andExpect(status().isOk()));
    assertThat(changed.get("role").asText()).isEqualTo("ORG_ADMIN");
    assertThat(changed.get("name").asText()).isEqualTo("Sam Lee");

    postJson(alex, "/api/admin/users",
        "{\"name\":\"Dup\",\"email\":\"SAM@example.org\",\"role\":\"STAFF\",\"password\":\"dup-password-12\"}")
        .andExpect(status().isConflict());
    JsonNode bad = json(postJson(alex, "/api/admin/users",
        "{\"name\":\"\",\"email\":\"nope\",\"role\":\"STAFF\",\"password\":\"short\"}").andExpect(status().isBadRequest()));
    assertThat(bad.get("problems")).hasSize(3);
    postJson(alex, "/api/admin/users",
        "{\"name\":\"P\",\"email\":\"p@example.org\",\"role\":\"PLATFORM_ADMIN\",\"password\":\"p-password-123\"}")
        .andExpect(status().isBadRequest());
  }

  @Test
  void cannotEditUserOfAnotherOrg() throws Exception {
    var root = platformAdmin();
    postJson(root, "/api/platform/organizations", """
        {"name":"Third center","admin":{"name":"Kim","email":"kim@third.example","password":"kim-password-12"}}
        """).andExpect(status().isCreated());
    var kim = signIn("kim@third.example", "kim-password-12");
    String kimId = json(mvc.perform(get("/api/admin/users").session(kim))).get(0).get("userId").asText();

    var alex = signIn("alex@example.org", SEED);
    postJson(alex, "/api/admin/users/" + kimId, "{\"active\":false}").andExpect(status().isNotFound());
    postJson(alex, "/api/admin/users/not-a-uuid", "{\"active\":false}").andExpect(status().isNotFound());
    assertThat(json(mvc.perform(get("/api/admin/users").session(alex))).findValuesAsText("email"))
        .doesNotContain("kim@third.example");
    signIn("kim@third.example", "kim-password-12");
  }

  private String newUser(MockHttpSession admin, String name, String role) throws Exception {
    return json(postJson(admin, "/api/admin/users", "{\"name\":\"" + name + "\",\"email\":\"" + name
        + "@example.org\",\"role\":\"" + role + "\",\"password\":\"" + name + "-password-12\"}")
        .andExpect(status().isCreated())).get("userId").asText();
  }

  @Test
  void aDisabledUserLosesTheirSessionAtOnceAndCantSignIn() throws Exception {
    var alex = signIn("alex@example.org", SEED);
    String kai = newUser(alex, "kai", "STAFF");
    var kaiSession = signIn("kai@example.org", "kai-password-12");
    mvc.perform(get("/api/packets").session(kaiSession)).andExpect(status().isOk());

    postJson(alex, "/api/admin/users/" + kai, "{\"active\":false}").andExpect(status().isOk());

    mvc.perform(get("/api/packets").session(kaiSession)).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/auth/login").contentType("application/json")
        .content("{\"email\":\"kai@example.org\",\"password\":\"kai-password-12\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void aDemotedOrgAdminLosesAdminRightsAtOnceAndCantRestoreThemselves() throws Exception {
    var alex = signIn("alex@example.org", SEED);
    String mo = newUser(alex, "mo", "ORG_ADMIN");
    var moSession = signIn("mo@example.org", "mo-password-12");
    mvc.perform(get("/api/admin/users").session(moSession)).andExpect(status().isOk());

    postJson(alex, "/api/admin/users/" + mo, "{\"role\":\"STAFF\"}").andExpect(status().isOk());

    mvc.perform(get("/api/admin/users").session(moSession)).andExpect(status().isForbidden());
    postJson(moSession, "/api/admin/users/" + mo, "{\"role\":\"ORG_ADMIN\"}").andExpect(status().isForbidden());
    assertThat(json(mvc.perform(get("/api/me").session(moSession))).get("role").asText()).isEqualTo("STAFF");
    mvc.perform(get("/api/packets").session(moSession)).andExpect(status().isOk());
  }

  @Test
  void aDisabledOrgAdminCanBeDemoted() throws Exception {
    var alex = signIn("alex@example.org", SEED);
    String ny = newUser(alex, "ny", "ORG_ADMIN");
    postJson(alex, "/api/admin/users/" + ny, "{\"active\":false}").andExpect(status().isOk());
    // Alex stays the only active Org admin; demoting a disabled admin removes no active one.
    JsonNode u = json(postJson(alex, "/api/admin/users/" + ny, "{\"role\":\"STAFF\"}").andExpect(status().isOk()));
    assertThat(u.get("role").asText()).isEqualTo("STAFF");
  }

  @Test
  void anEmailLongerThan100CharactersIsRefused() throws Exception {
    var alex = signIn("alex@example.org", SEED);
    String email = "a".repeat(95) + "@example.org";
    JsonNode bad = json(postJson(alex, "/api/admin/users", "{\"name\":\"Long\",\"email\":\"" + email
        + "\",\"role\":\"STAFF\",\"password\":\"long-password-12\"}").andExpect(status().isBadRequest()));
    assertThat(bad.get("message").asText()).isEqualTo("The email address can have at most 100 characters.");
  }

  /**
   * The last-active-admin rule in AdminUserController can't be reached through the API: the caller is an active Org
   * admin, so a different active admin is never the last one, and the caller is stopped by the self rule. It guards
   * against stale sessions, which CurrentAccountFilter already ends.
   */
  @Test
  void anOrgAdminCantDisableOrDemoteThemselves() throws Exception {
    var root = platformAdmin();
    postJson(root, "/api/platform/organizations", """
        {"name":"Fourth center","admin":{"name":"Lee","email":"lee@fourth.example","password":"lee-password-12"}}
        """).andExpect(status().isCreated());
    var lee = signIn("lee@fourth.example", "lee-password-12");
    String leeId = json(mvc.perform(get("/api/admin/users").session(lee))).get(0).get("userId").asText();
    JsonNode e = json(postJson(lee, "/api/admin/users/" + leeId, "{\"active\":false}").andExpect(status().isConflict()));
    assertThat(e.get("message").asText()).isEqualTo("You can't disable or demote your own account.");
    postJson(lee, "/api/admin/users/" + leeId, "{\"role\":\"STAFF\"}").andExpect(status().isConflict());
  }

  @Test
  void staffGets403OnEveryAdminEndpointAndPlatformAdminSeesNoPacketData() throws Exception {
    var dana = signIn("dana@example.org", SEED);
    var root = platformAdmin();
    List<String> checked = new ArrayList<>();
    mappings.getHandlerMethods().keySet().forEach(info -> info.getPatternValues().forEach(path -> {
      if (path.startsWith("/api/admin") || path.startsWith("/api/platform")) {
        info.getMethodsCondition().getMethods().forEach(m -> {
          String concrete = path.replaceAll("\\{[^}]+}", "00000000-0000-0000-0000-000000000000");
          try {
            var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .request(org.springframework.http.HttpMethod.valueOf(m.name()), concrete).session(dana)
                .contentType("application/json").content("{}");
            mvc.perform(req).andExpect(status().isForbidden());
            checked.add(m + " " + path);
          } catch (Exception ex) {
            throw new AssertionError(m + " " + path, ex);
          }
        });
      }
    }));
    assertThat(checked).isNotEmpty();
    // TI-07: a platform admin reaches no packet, approval or plugin data, and Org admin screens neither.
    for (String path : List.of("/api/packets", "/api/approvals", "/api/outbox", "/api/plugins", "/api/admin/users")) {
      mvc.perform(get(path).session(root)).andExpect(status().isForbidden());
    }
    var alex = signIn("alex@example.org", SEED);
    mvc.perform(get("/api/platform/organizations").session(alex)).andExpect(status().isForbidden());
    mvc.perform(get("/api/packets").session(alex)).andExpect(status().isOk());
  }
}
