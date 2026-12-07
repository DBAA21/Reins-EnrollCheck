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
import org.springframework.test.web.servlet.MockMvc;

/**
 * DR-07: a whole review (sign-in, a failed sign-in, upload, review, document view, audit log) writes JSON lines with
 * requestId and orgId, and no output contains the document's text or a password.
 *
 * <p>The JSON comes from the encoder prod's console uses (Spring Boot's logstash structured format, set in
 * application-prod.yml), attached to the root logger for this test only. Switching the whole logging system to JSON
 * per test is not reliable: logging is set up once per JVM, and the setting would leak into later tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class LogHygieneTest {

  @Autowired MockMvc mvc;
  @Autowired org.springframework.core.env.Environment environment;

  /** Everything logged while {@code work} runs, as prod's JSON lines. */
  private String jsonLogsOf(ThrowingRunnable work) throws Exception {
    var context = (ch.qos.logback.classic.LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory();
    if (context.getObject(org.springframework.core.env.Environment.class.getName()) == null) {
      context.putObject(org.springframework.core.env.Environment.class.getName(), environment);
    }
    var encoder = new org.springframework.boot.logging.logback.StructuredLogEncoder();
    encoder.setContext(context);
    encoder.setFormat("logstash");
    encoder.start();
    var buffer = new java.io.ByteArrayOutputStream();
    var appender = new ch.qos.logback.core.OutputStreamAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
    appender.setContext(context);
    appender.setEncoder(encoder);
    appender.setOutputStream(buffer);
    appender.start();
    var root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    root.addAppender(appender);
    try {
      work.run();
    } finally {
      root.detachAppender(appender);
      appender.stop();
    }
    return buffer.toString(StandardCharsets.UTF_8);
  }

  @FunctionalInterface
  interface ThrowingRunnable {
    void run() throws Exception;
  }

  @Test
  void noSecretsOrDocumentTextInLogs(CapturedOutput output) throws Exception {
    String docMarker = "DOCMARKER" + UUID.randomUUID().toString().replace("-", "");
    String wrongPassword = "PWMARKER" + UUID.randomUUID().toString().replace("-", "");
    String[] packetId = new String[1];
    String json = jsonLogsOf(() -> packetId[0] = review(docMarker, wrongPassword));
    String id = packetId[0];

    String all = output.getAll() + json;
    assertThat(all).doesNotContain(docMarker).doesNotContain(wrongPassword).doesNotContain("test-only-seed-password");

    List<JsonNode> access = new ArrayList<>();
    for (String line : json.split("\\R")) {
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

  /** DR-14: a locked-out sign-in logs neither the email nor the client address. */
  @Test
  void aSignInLockoutLogsNoEmailOrAddress(CapturedOutput output) throws Exception {
    String email = "lockmarker-" + UUID.randomUUID().toString().replace("-", "") + "@example.org";
    String address = "198.51.100.231";
    String json = jsonLogsOf(() -> {
      for (int i = 0; i < 6; i++) {
        mvc.perform(post("/api/auth/login").contentType("application/json")
            .content("{\"email\":\"" + email + "\",\"password\":\"wrong\"}")
            .with(r -> {
              r.setRemoteAddr(address);
              return r;
            }));
      }
      mvc.perform(post("/api/auth/login").contentType("application/json")
              .content("{\"email\":\"" + email + "\",\"password\":\"wrong\"}")
              .with(r -> {
                r.setRemoteAddr(address);
                return r;
              }))
          .andExpect(status().isTooManyRequests());
    });
    String all = output.getAll() + json;
    assertThat(all).doesNotContain(email).doesNotContain(email.substring(0, 20)).doesNotContain(address);
  }

  /** Signs in (once wrongly), uploads a packet with the marker in its text, waits for the review, reads it back. */
  private String review(String docMarker, String wrongPassword) throws Exception {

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
    return id;
  }

  /** DR-07: prod's console writes those JSON lines (the format the test above encodes with). */
  @Test
  void prodLogsAreJson() {
    var yaml = new org.springframework.beans.factory.config.YamlPropertiesFactoryBean();
    yaml.setResources(new org.springframework.core.io.ClassPathResource("application-prod.yml"));
    assertThat(yaml.getObject()).containsEntry("logging.structured.format.console", "logstash");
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
