package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * DR-07: with JSON logs on, a whole review (sign-in, a failed sign-in, upload, review, document view, audit log)
 * writes JSON lines with requestId and orgId, and none of them contains the document's text or a password.
 */
@SpringBootTest(properties = "logging.structured.format.console=logstash")
@AutoConfigureMockMvc
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class LogHygieneTest {

  @Autowired MockMvc mvc;

  @Test
  void noSecretsOrDocumentTextInLogs(CapturedOutput output) throws Exception {
    String docMarker = "DOCMARKER" + UUID.randomUUID().toString().replace("-", "");
    String wrongPassword = "PWMARKER" + UUID.randomUUID().toString().replace("-", "");

    var nobody = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(nobody).contentType("application/json")
        .content("{\"email\":\"dana@example.org\",\"password\":\"" + wrongPassword + "\"}"))
        .andExpect(status().isUnauthorized());
    var dana = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(dana).contentType("application/json")
        .content("{\"email\":\"dana@example.org\",\"password\":\"test-only-seed-password\"}"))
        .andExpect(status().isOk());

    String form = Files.readString(Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md"))
        + "\n\nNote: " + docMarker + "\n";
    String id = Json.mapper().readTree(mvc.perform(multipart("/api/packets").session(dana)
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown",
                form.getBytes(StandardCharsets.UTF_8)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString()).get("packetId").asText();
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    JsonNode p;
    do {
      Thread.sleep(100);
      p = Json.mapper().readTree(mvc.perform(get("/api/packets/" + id).session(dana)).andReturn().getResponse()
          .getContentAsString());
    } while (!List.of("NEEDS_APPROVAL", "DONE", "FAILED").contains(p.get("status").asText())
        && Instant.now().isBefore(until));
    // The text really went through the review and is served back to the user, just never logged.
    assertThat(mvc.perform(get("/api/packets/" + id + "/documents/d1/pages").session(dana)).andReturn().getResponse()
        .getContentAsString()).contains(docMarker);
    mvc.perform(get("/api/packets/" + id + "/audit").session(dana)).andExpect(status().isOk());

    String all = output.getAll();
    assertThat(all).doesNotContain(docMarker).doesNotContain(wrongPassword).doesNotContain("test-only-seed-password");

    List<JsonNode> access = new ArrayList<>();
    for (String line : all.split("\\R")) {
      if (line.startsWith("{") && line.contains("org.enrollcheck.web.access")) {
        access.add(Json.mapper().readTree(line));
      }
    }
    assertThat(access).as("JSON access lines").isNotEmpty();
    assertThat(access).allSatisfy(j -> assertThat(j.path("requestId").asText()).isNotBlank());
    assertThat(access).filteredOn(j -> j.path("message").asText().contains("/api/packets/" + id))
        .isNotEmpty()
        .allSatisfy(j -> assertThat(j.path("orgId").asText()).isNotBlank());
  }

  @Test
  void theRequestIdIsEchoedAndAProxysIdIsKept() throws Exception {
    String mine = mvc.perform(get("/api/me")).andReturn().getResponse().getHeader("X-Request-Id");
    assertThat(UUID.fromString(mine)).isNotNull();
    assertThat(mvc.perform(get("/api/me").header("X-Request-Id", "proxy-1234-abcd")).andReturn().getResponse()
        .getHeader("X-Request-Id")).isEqualTo("proxy-1234-abcd");
    // Anything else is replaced with a fresh id.
    String spaced = mvc.perform(get("/api/me").header("X-Request-Id", "bad id with spaces")).andReturn().getResponse()
        .getHeader("X-Request-Id");
    assertThat(UUID.fromString(spaced)).isNotNull();
    // A request refused as cross-site still gets its id.
    var refused = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .post("/api/auth/logout").header("Origin", "https://elsewhere.example")).andReturn().getResponse();
    assertThat(refused.getStatus()).isEqualTo(403);
    assertThat(refused.getHeader("X-Request-Id")).isNotBlank();
    // A line break (log injection) is refused before the app sees it, and never echoed.
    var forged = mvc.perform(get("/api/me").header("X-Request-Id", "bad-id\nforged")).andReturn().getResponse();
    assertThat(String.valueOf(forged.getHeader("X-Request-Id"))).doesNotContain("forged");
  }
}
