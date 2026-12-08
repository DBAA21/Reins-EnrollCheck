package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The Settings screen's API (requirements section 5, DR-17, line S): defaults, save and read back, a rename seen in
 * /api/me, the organization's zone in /api/me, Org admin only (AC-04), the organization from the session only (TI-02),
 * every validation rule with its plain message in the form's order, and a duplicate name answered 409 with nothing
 * changed. Each test renames only an organization it created itself (review finding 3); the context is dropped
 * afterwards, so no later test class sees a changed organization.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class SettingsApiTest {

  @Autowired MockMvc mvc;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private MockHttpSession signIn(String email, String password) throws Exception {
    var session = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(session).contentType("application/json")
        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andExpect(status().isOk());
    return session;
  }

  private record Fresh(String name, MockHttpSession admin) {}

  /** A new organization with its own Org admin, made through the platform API (it gets the platform default zone). */
  private Fresh fresh() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    String id = UUID.randomUUID().toString().substring(0, 8);
    String name = "Settings org " + id;
    String email = "admin-" + id + "@settings.example";
    mvc.perform(post("/api/platform/organizations").session(root).contentType("application/json").content(
        "{\"name\":\"" + name + "\",\"admin\":{\"name\":\"Ada\",\"email\":\"" + email
            + "\",\"password\":\"ada-password-12\"}}")).andExpect(status().isCreated());
    return new Fresh(name, signIn(email, "ada-password-12"));
  }

  private ResultActions save(MockHttpSession s, String body) throws Exception {
    return mvc.perform(put("/api/admin/settings").session(s).contentType("application/json").content(body));
  }

  private static String body(String name, String sender, String contactName, String contactEmail, String zone) {
    return Json.mapper().createObjectNode().put("organizationName", name).put("emailSenderName", sender)
        .<com.fasterxml.jackson.databind.node.ObjectNode>set("escalationContact", Json.mapper().createObjectNode()
            .put("name", contactName).put("email", contactEmail))
        .put("timeZone", zone).toString();
  }

  @Test
  void anOrganizationThatSavedNothingReadsItsDefaults() throws Exception {
    var f = fresh();
    JsonNode s = json(mvc.perform(get("/api/admin/settings").session(f.admin())).andExpect(status().isOk()));
    assertThat(s.get("organizationName").asText()).isEqualTo(f.name());
    assertThat(s.get("emailSenderName").asText()).as("the sender defaults to the name").isEqualTo(f.name());
    assertThat(s.get("escalationContact").toString()).isEqualTo("{\"name\":\"\",\"email\":\"\"}");
    assertThat(s.get("timeZone").asText()).as("the platform default, written at creation").isEqualTo("UTC");
    List<String> fields = new ArrayList<>();
    s.fieldNames().forEachRemaining(fields::add);
    assertThat(fields).containsExactly("organizationName", "emailSenderName", "escalationContact", "timeZone");
  }

  @Test
  void aSaveIsReadBackAndTheRenameAndZoneShowInMe(CapturedOutput output) throws Exception {
    var f = fresh();
    assertThat(json(mvc.perform(get("/api/me").session(f.admin()))).get("organization").get("timeZone").asText())
        .isEqualTo("UTC");
    String renamed = f.name() + " renamed";
    String sent = body("  " + renamed + " ", "Front desk", "Jordan Lee", "jordan.lee@settings.example",
        "America/New_York");

    JsonNode saved = json(save(f.admin(), sent).andExpect(status().isOk()));

    String expected = body(renamed, "Front desk", "Jordan Lee", "jordan.lee@settings.example", "America/New_York");
    assertThat(saved.toString()).as("trimmed, and what was saved").isEqualTo(expected);
    assertThat(json(mvc.perform(get("/api/admin/settings").session(f.admin()))).toString()).isEqualTo(expected);
    JsonNode me = json(mvc.perform(get("/api/me").session(f.admin()))).get("organization");
    assertThat(me.get("name").asText()).isEqualTo(renamed);
    assertThat(me.get("timeZone").asText()).isEqualTo("America/New_York");

    // DR-07: the log names the changed fields, never their values.
    assertThat(output.getOut()).contains("changed: [organizationName, emailSenderName, escalationContact, timeZone]")
        .doesNotContain(renamed).doesNotContain("Front desk").doesNotContain("Jordan Lee")
        .doesNotContain("jordan.lee@settings.example");

    // A saved sender name no longer follows a rename; clearing the contact stores none again.
    save(f.admin(), body(f.name() + " again", "Front desk", "", "", "America/New_York")).andExpect(status().isOk());
    JsonNode again = json(mvc.perform(get("/api/admin/settings").session(f.admin())));
    assertThat(again.get("emailSenderName").asText()).isEqualTo("Front desk");
    assertThat(again.get("escalationContact").toString()).isEqualTo("{\"name\":\"\",\"email\":\"\"}");
  }

  @Test
  void theSeededOrganizationsShowTheirZoneInMe() throws Exception {
    var dana = signIn("dana@example.org", "test-only-seed-password");
    assertThat(json(mvc.perform(get("/api/me").session(dana))).get("organization").get("timeZone").asText())
        .isEqualTo("UTC");
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    assertThat(json(mvc.perform(get("/api/me").session(root))).get("organization").isNull()).isTrue();
  }

  @Test
  void staffAndThePlatformAdminCantReadOrSaveSettings() throws Exception {
    String any = body("X", "X", "", "", "UTC");
    for (var s : List.of(signIn("dana@example.org", "test-only-seed-password"),
        signIn("platform-admin@example.org", "test-only-platform-admin"))) {
      mvc.perform(get("/api/admin/settings").session(s)).andExpect(status().isForbidden());
      save(s, any).andExpect(status().isForbidden());
    }
    assertThat(json(mvc.perform(get("/api/admin/settings")
        .session(signIn("alex@example.org", "test-only-seed-password")))).get("organizationName").asText())
        .isEqualTo("Test organization");
  }

  /** TI-02: an organization id in the body is ignored; the save lands in the session's organization only. */
  @Test
  void anOrgIdInTheBodyIsIgnored() throws Exception {
    var f = fresh();
    var sam = signIn("sam@second-test.example", "test-only-seed-password");
    String secondId = json(mvc.perform(get("/api/me").session(sam))).get("organization").get("orgId").asText();
    JsonNode secondBefore = json(mvc.perform(get("/api/admin/settings").session(sam)));
    String withOrgId = "{\"orgId\":\"" + secondId + "\"," + body(f.name() + " own", "Desk", "", "", "America/Denver")
        .substring(1);

    save(f.admin(), withOrgId).andExpect(status().isOk());

    assertThat(json(mvc.perform(get("/api/admin/settings").session(f.admin()))).get("organizationName").asText())
        .isEqualTo(f.name() + " own");
    assertThat(json(mvc.perform(get("/api/admin/settings").session(sam)))).isEqualTo(secondBefore);
  }

  @Test
  void anotherOrganizationsNameIs409AndNothingChanges() throws Exception {
    var f = fresh();
    JsonNode before = json(mvc.perform(get("/api/admin/settings").session(f.admin())));

    JsonNode refused = json(save(f.admin(), body("SECOND test organization", "Desk", "", "", "America/Denver"))
        .andExpect(status().isConflict()));

    assertThat(refused.get("message").asText())
        .isEqualTo("Another organization already uses this name. Choose a different one.");
    assertThat(json(mvc.perform(get("/api/admin/settings").session(f.admin())))).isEqualTo(before);
  }

  @Test
  void changingOnlyTheCaseOfItsOwnNameIsAllowed() throws Exception {
    var f = fresh();
    save(f.admin(), body(f.name().toUpperCase(), "Desk", "", "", "UTC")).andExpect(status().isOk());
    assertThat(json(mvc.perform(get("/api/admin/settings").session(f.admin()))).get("organizationName").asText())
        .isEqualTo(f.name().toUpperCase());
  }

  static Stream<Arguments> invalid() {
    String longName = "n".repeat(121);
    return Stream.of(
        Arguments.of(body("", "Desk", "", "", "UTC"), "Enter the organization's name."),
        Arguments.of(body("   ", "Desk", "", "", "UTC"), "Enter the organization's name."),
        Arguments.of(body(longName, "Desk", "", "", "UTC"),
            "Use one line of at most 120 characters for the organization's name."),
        Arguments.of(body("Org", "", "", "", "UTC"), "Enter a sender name."),
        Arguments.of(body("Org", "s".repeat(101), "", "", "UTC"),
            "Use one line of at most 100 characters for the sender name."),
        Arguments.of(body("Org", "Front\ndesk", "", "", "UTC"),
            "Use one line of at most 100 characters for the sender name."),
        Arguments.of(body("Org", "Desk", "c".repeat(101), "c@example.org", "UTC"),
            "Use one line of at most 100 characters for the escalation contact's name."),
        Arguments.of(body("Org", "Desk", "Jo", "not-an-email", "UTC"), "Enter an email address like name@example.org."),
        Arguments.of(body("Org", "Desk", "Jo", "a".repeat(250) + "@x.org", "UTC"),
            "Enter an email address like name@example.org."),
        Arguments.of(body("Org", "Desk", "Jo", "", "UTC"), "Enter the escalation contact's email, or clear the name."),
        Arguments.of(body("Org", "Desk", "", "", "Mars/Olympus"), "Choose a time zone from the list."),
        Arguments.of(body("Org", "Desk", "", "", ""), "Choose a time zone from the list."),
        Arguments.of("{\"organizationName\":\"Org\",\"emailSenderName\":\"Desk\","
            + "\"escalationContact\":{\"name\":\"\",\"email\":\"\"}}", "Choose a time zone from the list."),
        Arguments.of("{\"organizationName\":\"Org\",\"emailSenderName\":\"Desk\",\"timeZone\":\"UTC\"}",
            "Fill in the settings form."),
        Arguments.of("", "Fill in the settings form."));
  }

  @ParameterizedTest
  @MethodSource("invalid")
  void eachInvalidFieldIs400WithItsPlainMessageAndNothingChanges(String sent, String message) throws Exception {
    var alex = signIn("alex@example.org", "test-only-seed-password");
    JsonNode before = json(mvc.perform(get("/api/admin/settings").session(alex)));
    JsonNode refused = json(save(alex, sent).andExpect(status().isBadRequest()));
    assertThat(refused.get("problems").get(0).asText()).isEqualTo(message);
    assertThat(json(mvc.perform(get("/api/admin/settings").session(alex)))).isEqualTo(before);
  }

  /** The page shows only the first problem, so the server lists them in the form's order. */
  @Test
  void problemsComeInTheFormsOrder() throws Exception {
    var alex = signIn("alex@example.org", "test-only-seed-password");
    JsonNode refused = json(save(alex, body("", "", "Jo", "bad", "EST")).andExpect(status().isBadRequest()));
    List<String> problems = new ArrayList<>();
    refused.get("problems").forEach(p -> problems.add(p.asText()));
    assertThat(problems).containsExactly("Enter the organization's name.", "Enter a sender name.",
        "Enter an email address like name@example.org.", "Choose a time zone from the list.");
  }

  /** Review finding 7: exact IANA region ids and UTC; no offsets, Etc/, legacy links, short ids or wrong case. */
  @ParameterizedTest
  @ValueSource(strings = {"Z", "+05:00", "UTC+5", "GMT", "EST", "Japan", "Etc/GMT+5", "Etc/UTC", "US/Eastern",
      "Canada/Pacific", "SystemV/EST5", "america/new_york", "AMERICA/NEW_YORK", "utc", "America/Nowhere"})
  void zonesOutsideTheRuleAreRefused(String zone) {
    assertThat(TimeZones.allowed(zone)).as(zone).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"UTC", "America/New_York", "America/Los_Angeles", "America/Phoenix", "Pacific/Honolulu",
      "America/Anchorage", "Pacific/Kiritimati", "Pacific/Pago_Pago", "America/Argentina/Buenos_Aires"})
  void regionZonesAndUtcAreAccepted(String zone) throws Exception {
    assertThat(TimeZones.allowed(zone)).as(zone).isTrue();
  }

  @Test
  void anAcceptedZoneIsStoredAsGiven() throws Exception {
    var f = fresh();
    save(f.admin(), body(f.name(), "Desk", "", "", "Pacific/Kiritimati")).andExpect(status().isOk());
    assertThat(json(mvc.perform(get("/api/admin/settings").session(f.admin()))).get("timeZone").asText())
        .isEqualTo("Pacific/Kiritimati");
  }
}
