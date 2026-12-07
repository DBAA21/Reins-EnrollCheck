package org.enrollcheck.web;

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
import java.util.Set;
import org.enrollcheck.core.util.Json;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Test support for organization knowledge through the API: sign in, upload policies, review packets, wait. */
final class KnowledgeTestSupport {

  static final String SEED = "test-only-seed-password";

  private final MockMvc mvc;

  KnowledgeTestSupport(MockMvc mvc) {
    this.mvc = mvc;
  }

  static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  MockHttpSession signIn(String email, String password) throws Exception {
    var s = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(s).contentType("application/json")
        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andExpect(status().isOk());
    return s;
  }

  /** A second organization with an Org admin, made through the platform API; answers the admin's session. */
  MockHttpSession organization(String name, String adminEmail) throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    mvc.perform(post("/api/platform/organizations").session(root).contentType("application/json").content(
        "{\"name\":\"" + name + "\",\"admin\":{\"name\":\"admin\",\"email\":\"" + adminEmail
            + "\",\"password\":\"admin-password-12\"}}")).andExpect(status().isCreated());
    return signIn(adminEmail, "admin-password-12");
  }

  ResultActions uploadPolicy(MockHttpSession s, String pluginId, String fileName, String text) throws Exception {
    return mvc.perform(multipart("/api/admin/knowledge").session(s)
        .file(new MockMultipartFile("files", fileName, "text/markdown", text.getBytes(StandardCharsets.UTF_8)))
        .param("pluginId", pluginId));
  }

  /** Uploads one policy and waits until it is READY; answers its first passage's chunkId. */
  String readyPolicy(MockHttpSession s, String pluginId, String fileName, String text) throws Exception {
    String id = json(uploadPolicy(s, pluginId, fileName, text).andExpect(status().isAccepted()))
        .get(0).get("documentId").asText();
    awaitDocument(s, id, "READY");
    for (JsonNode p : json(mvc.perform(get("/api/admin/knowledge/passages").param("pluginId", pluginId).session(s))
        .andExpect(status().isOk()))) {
      if (p.get("documentId").asText().equals(id)) {
        return p.get("chunkId").asText();
      }
    }
    throw new AssertionError("no passage of " + id);
  }

  JsonNode awaitDocument(MockHttpSession s, String documentId, String wanted) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(20));
    while (Instant.now().isBefore(until)) {
      for (JsonNode d : json(mvc.perform(get("/api/admin/knowledge").session(s)).andExpect(status().isOk()))) {
        if (d.get("documentId").asText().equals(documentId) && d.get("status").asText().equals(wanted)) {
          return d;
        }
      }
      Thread.sleep(50);
    }
    throw new AssertionError("document " + documentId + " did not reach " + wanted);
  }

  /** Uploads the library-card sample packet; answers its id. */
  String uploadPacket(MockHttpSession s) throws Exception {
    var form = Path.of("..", "plugin-stub", "samples", "missing-address", "application_form.md");
    return json(mvc.perform(multipart("/api/packets").session(s)
            .file(new MockMultipartFile("files", "application_form.md", "text/markdown", Files.readAllBytes(form)))
            .param("pluginId", "library-card")
            .param("applicant", "{\"applicantName\":\"Riley Sample\",\"residency\":\"local\",\"email\":\"r@example.org\"}")
            .param("documentTypes", "{\"application_form.md\":\"application_form\"}"))
        .andExpect(status().isAccepted())).get("packetId").asText();
  }

  /**
   * Waits until the packet's review has ended. A document request waiting for approval is rejected first, so the
   * session ends and doesn't hold one of the few concurrent review slots (FR-07).
   */
  JsonNode finishedPacket(MockHttpSession s, String id) throws Exception {
    JsonNode p = awaitPacket(s, id, Set.of("NEEDS_APPROVAL", "DONE", "FAILED"));
    if (!p.get("status").asText().equals("NEEDS_APPROVAL")) {
      return p;
    }
    for (JsonNode a : p.get("actions")) {
      mvc.perform(post("/api/approvals/" + a.get("actionId").asText()).session(s).contentType("application/json")
          .content("{\"decision\":\"REJECT\",\"reason\":\"test\"}")).andExpect(status().isOk());
    }
    return awaitPacket(s, id, Set.of("DONE", "FAILED"));
  }

  JsonNode awaitPacket(MockHttpSession s, String id, Set<String> statuses) throws Exception {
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
}
