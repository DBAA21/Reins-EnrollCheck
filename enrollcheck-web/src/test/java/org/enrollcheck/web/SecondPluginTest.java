package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * M4: a second domain plugin shows up through the same API with no web or frontend change: its form, its document
 * types, and the findings of one of its packets. The test names no domain word; it reads everything from the API.
 */
@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = "dana", roles = "STAFF")
class SecondPluginTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
  }

  @Autowired MockMvc mvc;

  private JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  @Test
  void theOnboardingPluginIsOfferedAndItsPacketIsReviewed() throws Exception {
    JsonNode plugins = json(mvc.perform(get("/api/plugins")).andExpect(status().isOk()));
    JsonNode plugin = null;
    for (JsonNode p : plugins) {
      if (p.get("id").asText().equals("onboarding-ma")) {
        plugin = p;
      }
    }
    assertThat(plugin).as("installed plugins: %s", plugins.findValuesAsText("id")).isNotNull();
    assertThat(plugin.get("applicantFields").findValuesAsText("id"))
        .containsExactly("employeeName", "dateOfBirth", "startDate", "residency", "email");
    assertThat(plugin.get("documentTypes")).hasSize(5);

    Path sample = Path.of("..", "plugin-onboarding-ma", "samples", "missing-i9");
    var manifest = Json.mapper().readTree(sample.resolve("manifest.json").toFile());
    var upload = multipart("/api/packets").param("pluginId", "onboarding-ma")
        .param("applicant", manifest.get("applicant").toString());
    var types = Json.mapper().createObjectNode();
    for (JsonNode d : manifest.get("documents")) {
      String file = d.get("file").asText();
      upload.file(new MockMultipartFile("files", file, "text/markdown", Files.readAllBytes(sample.resolve(file))));
      types.put(file, d.get("type").asText());
    }
    upload.param("documentTypes", types.toString());
    String id = json(mvc.perform(upload).andExpect(status().isAccepted())).get("packetId").asText();

    JsonNode p = null;
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      p = json(mvc.perform(get("/api/packets/" + id)).andExpect(status().isOk()));
      if (!p.get("status").asText().equals("REVIEWING")) {
        break;
      }
      Thread.sleep(100);
    }
    assertThat(p.get("status").asText()).isEqualTo("NEEDS_APPROVAL");
    assertThat(p.get("applicantName").asText()).isEqualTo(manifest.get("applicant").get("employeeName").asText());
    assertThat(p.get("findings").findValuesAsText("requirementId")).contains("OB-01", "OB-02");
    assertThat(p.get("findings").findValuesAsText("summary")).contains("Form I-9 is missing.");
    assertThat(p.get("actions").get(0).get("recipientEmail").asText())
        .isEqualTo(manifest.get("applicant").get("email").asText());
  }
}
