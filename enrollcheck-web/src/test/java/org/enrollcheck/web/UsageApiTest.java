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
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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

/**
 * DR-15: an Org admin reads their organization's monthly usage; a platform admin reads every organization's month as
 * counts only (TI-07); Staff and Org admins can't reach what isn't theirs.
 */
@SpringBootTest
@AutoConfigureMockMvc
class UsageApiTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
  }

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

  private void reviewOne(MockHttpSession s) throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    String id = json(mvc.perform(multipart("/api/packets").session(s)
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown", Files.readAllBytes(form)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      String st = json(mvc.perform(get("/api/packets/" + id).session(s))).get("status").asText();
      if (List.of("NEEDS_APPROVAL", "DONE", "FAILED").contains(st)) {
        return;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("the review did not finish");
  }

  @Test
  void anOrgAdminReadsTheirOrganizationsMonths() throws Exception {
    var alex = signIn("alex@example.org", "test-only-seed-password");
    reviewOne(alex);

    JsonNode months = json(mvc.perform(get("/api/admin/usage").session(alex)).andExpect(status().isOk()));
    assertThat(months).hasSize(6);
    YearMonth now = YearMonth.now(ZoneOffset.UTC);
    assertThat(months.get(0).get("month").asText()).isEqualTo(now.toString());
    assertThat(months.get(5).get("month").asText()).isEqualTo(now.minusMonths(5).toString());
    assertThat(months.get(0).get("reviews").asLong()).isPositive();
    assertThat(months.get(0).get("llmCalls").asLong()).isPositive();
    assertThat(months.get(0).get("inputTokens").asLong()).isNotNegative();
    assertThat(months.get(1).get("reviews").asLong()).isZero();
    List<String> fields = new ArrayList<>();
    months.get(0).fieldNames().forEachRemaining(fields::add);
    assertThat(fields).containsExactlyInAnyOrder("month", "reviews", "llmCalls", "inputTokens", "outputTokens");

    assertThat(json(mvc.perform(get("/api/admin/usage?months=2").session(alex)))).hasSize(2);
    mvc.perform(get("/api/admin/usage?months=0").session(alex)).andExpect(status().isBadRequest());
    mvc.perform(get("/api/admin/usage?months=25").session(alex)).andExpect(status().isBadRequest());
  }

  @Test
  void aPlatformAdminReadsEveryOrganizationsCountsOnly() throws Exception {
    var alex = signIn("alex@example.org", "test-only-seed-password");
    reviewOne(alex);
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");

    JsonNode orgs = json(mvc.perform(get("/api/platform/usage").session(root)).andExpect(status().isOk()));
    JsonNode test = null;
    for (JsonNode o : orgs) {
      if (o.get("name").asText().equals("Test organization")) {
        test = o;
      }
    }
    assertThat(test).isNotNull();
    assertThat(test.get("reviews").asLong()).isPositive();
    assertThat(test.get("month").asText()).isEqualTo(YearMonth.now(ZoneOffset.UTC).toString());
    List<String> fields = new ArrayList<>();
    test.fieldNames().forEachRemaining(fields::add);
    // TI-07: counts and the organization's name, nothing about its packets.
    assertThat(fields).containsExactlyInAnyOrder("orgId", "name", "month", "reviews", "llmCalls", "inputTokens",
        "outputTokens");

    JsonNode old = json(mvc.perform(get("/api/platform/usage?month=2001-01").session(root)).andExpect(status().isOk()));
    assertThat(old.findValuesAsText("reviews")).containsOnly("0");
    mvc.perform(get("/api/platform/usage?month=January").session(root)).andExpect(status().isBadRequest());
  }

  @Test
  void staffAndOrgAdminsCantReachWhatIsntTheirs() throws Exception {
    var dana = signIn("dana@example.org", "test-only-seed-password");
    var alex = signIn("alex@example.org", "test-only-seed-password");
    mvc.perform(get("/api/admin/usage").session(dana)).andExpect(status().isForbidden());
    mvc.perform(get("/api/platform/usage").session(alex)).andExpect(status().isForbidden());
    mvc.perform(get("/api/platform/usage").session(dana)).andExpect(status().isForbidden());
  }
}
