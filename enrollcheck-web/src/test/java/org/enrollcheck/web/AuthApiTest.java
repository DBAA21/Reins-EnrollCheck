package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserStore;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** AC-01, AC-02, AC-05, UI-13: email sign-in, the CurrentUser shape, sign-out and expired sessions. */
@SpringBootTest
@AutoConfigureMockMvc
@org.junit.jupiter.api.extension.ExtendWith(OutputCaptureExtension.class)
class AuthApiTest {

  static final String SEED = "test-only-seed-password";

  @Autowired MockMvc mvc;
  @Autowired UserStore users;
  @Autowired AccountService accounts;

  @Value("${server.servlet.session.timeout}") String sessionTimeout;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private ResultActions login(MockHttpSession s, String email, String password) throws Exception {
    return mvc.perform(post("/api/auth/login").session(s).contentType("application/json")
        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
  }

  @Test
  void signInWithEmailAndPassword() throws Exception {
    var s = new MockHttpSession();
    JsonNode me = json(login(s, "Dana@Example.org", SEED).andExpect(status().isOk()));
    assertThat(me.get("name").asText()).isEqualTo("dana");
    assertThat(me.get("email").asText()).isEqualTo("dana@example.org");
    assertThat(me.get("role").asText()).isEqualTo("STAFF");
    assertThat(me.get("organization").get("name").asText()).isEqualTo("Test organization");
    assertThat(me.get("organization").get("orgId").asText()).hasSize(36);
    assertThat(me.get("userId").asText()).hasSize(36);
    assertThat(json(mvc.perform(get("/api/me").session(s)).andExpect(status().isOk()))).isEqualTo(me);
    assertThat(users.findByEmail("dana@example.org").orElseThrow().lastSignInAt()).isNotNull();
  }

  @Test
  void signInChangesTheSessionIdAndKeepsNoPasswordHash() throws Exception {
    var s = new MockHttpSession();
    String before = s.getId();
    var result = login(s, "dana@example.org", SEED).andExpect(status().isOk()).andReturn();
    var session = (MockHttpSession) result.getRequest().getSession(false);
    assertThat(session.getId()).as("session fixation").isNotEqualTo(before);
    var context = (org.springframework.security.core.context.SecurityContext) session.getAttribute(
        org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
    var user = (SignedInUser) context.getAuthentication().getPrincipal();
    assertThat(user.getPassword()).as("the session keeps no password hash").isNull();
    assertThat(context.getAuthentication().getCredentials()).isNull();
  }

  @Test
  void aPlatformAdminHasNoOrganization() throws Exception {
    JsonNode me = json(login(new MockHttpSession(), "platform-admin@example.org", "test-only-platform-admin")
        .andExpect(status().isOk()));
    assertThat(me.get("role").asText()).isEqualTo("PLATFORM_ADMIN");
    assertThat(me.get("organization").isNull()).isTrue();
  }

  @Test
  void wrongPasswordUnknownEmailAndDisabledAccountGetTheSamePlain401() throws Exception {
    var org = users.findByEmail("dana@example.org").orElseThrow().orgId();
    var off = accounts.create(org, "Off", "off@example.org", Role.STAFF, SEED);
    users.update(org, off.withChanges(null, null, false));
    for (String[] c : new String[][] {{"dana@example.org", "wrong-password"}, {"nobody@example.org", SEED},
        {"off@example.org", SEED}}) {
      JsonNode e = json(login(new MockHttpSession(), c[0], c[1]).andExpect(status().isUnauthorized()));
      assertThat(e.get("message").asText()).as(c[0]).isEqualTo("That email and password don't match an account.");
    }
    mvc.perform(post("/api/auth/login").contentType("application/json").content("{}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void noPlainPasswordInStoreOrLogs(CapturedOutput output) throws Exception {
    var org = users.findByEmail("dana@example.org").orElseThrow().orgId();
    String password = "a-very-recognizable-password-123";
    accounts.create(org, "Pat", "pat@example.org", Role.STAFF, password);
    login(new MockHttpSession(), "pat@example.org", password).andExpect(status().isOk());
    login(new MockHttpSession(), "pat@example.org", password + "x").andExpect(status().isUnauthorized());
    String hash = users.findByEmail("pat@example.org").orElseThrow().passwordHash();
    assertThat(hash).startsWith("$2").doesNotContain(password);
    assertThat(output.getAll()).doesNotContain(password);
  }

  @Test
  void signOutEndsTheSessionAndAnExpiredSessionGets401() throws Exception {
    var s = new MockHttpSession();
    login(s, "dana@example.org", SEED).andExpect(status().isOk());
    mvc.perform(post("/api/auth/logout").session(s)).andExpect(status().isNoContent());
    mvc.perform(get("/api/me").session(s)).andExpect(status().isUnauthorized());

    // AC-05: an expired session behaves like a signed-out one, and logging out of it still answers 204.
    var expired = new MockHttpSession();
    login(expired, "dana@example.org", SEED).andExpect(status().isOk());
    expired.invalidate();
    mvc.perform(get("/api/packets").session(expired)).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/auth/logout").session(expired)).andExpect(status().isNoContent());
    mvc.perform(post("/api/auth/logout")).andExpect(status().isNoContent());
    assertThat(sessionTimeout).as("sessions expire after inactivity").isEqualTo("30m");
  }

  @Test
  void noPasswordOrHashInRepoConfig() throws Exception {
    // AC-02: no default account or password ships in the app's own configuration.
    try (Stream<Path> files = Files.list(Path.of("src", "main", "resources"))) {
      for (Path f : files.filter(p -> p.getFileName().toString().startsWith("application")).toList()) {
        String text = Files.readString(f);
        assertThat(text).as(f.toString()).doesNotContainPattern("\\$2[aby]\\$").doesNotContain("password-hash");
        assertThat(text).as(f.toString()).doesNotContainPattern("(?im)^\\s*ENROLLCHECK_[A-Z_]*PASSWORD\\s*:");
      }
    }
  }
}
