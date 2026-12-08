package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.OrgId;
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

/**
 * DR-16 through the API, on the in-memory stores: only a platform admin deletes an organization, named by its exact
 * name; the organization is locked at once (sign-in refused, sessions end, new packets refused); the job removes
 * everything of it and nothing of another; the platform's views hold no organization data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class OffboardingApiTest {

  static final String SEED = "test-only-seed-password";

  @Autowired MockMvc mvc;
  @Autowired InMemoryOrganizationStore orgs;
  @Autowired PacketService packets;
  @Autowired WebSettings web;

  private static JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  private MockHttpSession signIn(String email, String password) throws Exception {
    var s = new MockHttpSession();
    mvc.perform(post("/api/auth/login").session(s).contentType("application/json")
        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andExpect(status().isOk());
    return s;
  }

  private int signInStatus(String email, String password) throws Exception {
    return mvc.perform(post("/api/auth/login").contentType("application/json")
        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andReturn().getResponse()
        .getStatus();
  }

  private ResultActions postJson(MockHttpSession s, String path, String body) throws Exception {
    return mvc.perform(post(path).session(s).contentType("application/json").content(body));
  }

  private String newOrganization(MockHttpSession root, String name, String email) throws Exception {
    return json(postJson(root, "/api/platform/organizations", "{\"name\":\"" + name + "\",\"admin\":{\"name\":\"n\","
        + "\"email\":\"" + email + "\",\"password\":\"long-password-1\"}}").andExpect(status().isCreated()))
        .get("orgId").asText();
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

  private void awaitPacket(MockHttpSession s, String id) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      String st = json(mvc.perform(get("/api/packets/" + id).session(s))).get("status").asText();
      if (!Set.of("UPLOADED", "REVIEWING").contains(st)) {
        return;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("packet " + id + " still under review");
  }

  private JsonNode awaitJob(MockHttpSession root, String jobId, String state) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      JsonNode j = json(mvc.perform(get("/api/platform/organizations/deletions/" + jobId).session(root))
          .andExpect(status().isOk()));
      if (j.get("state").asText().equals(state)) {
        return j;
      }
      Thread.sleep(50);
    }
    throw new AssertionError("deletion " + jobId + " did not reach " + state);
  }

  @Test
  void onlyAPlatformAdminDeletesAndOnlyByTheExactName() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    newOrganization(root, "Gated org", "gated-admin@gated.example");
    var gatedAdmin = signIn("gated-admin@gated.example", "long-password-1");
    for (var s : List.of(signIn("alex@example.org", SEED), signIn("dana@example.org", SEED), gatedAdmin)) {
      postJson(s, "/api/platform/organizations/delete", "{\"organizationName\":\"Gated org\"}")
          .andExpect(status().isForbidden());
      mvc.perform(get("/api/platform/organizations/deletions").session(s)).andExpect(status().isForbidden());
      mvc.perform(get("/api/platform/organizations/deletions/" + java.util.UUID.randomUUID()).session(s))
          .andExpect(status().isForbidden());
      mvc.perform(post("/api/platform/organizations/deletions/" + java.util.UUID.randomUUID() + "/retry").session(s))
          .andExpect(status().isForbidden());
    }
    for (String wrong : List.of("gated org", "GATED ORG", "Gated", "Gated org ", "")) {
      assertThat(json(postJson(root, "/api/platform/organizations/delete",
          "{\"organizationName\":\"" + wrong + "\"}").andExpect(status().isBadRequest())).get("message").asText())
          .as(wrong).isEqualTo(OffboardingService.TYPE_EXACT_NAME);
    }
    postJson(root, "/api/platform/organizations/delete", "{}").andExpect(status().isBadRequest());
    // Nothing happened: the organization's admin still works.
    mvc.perform(get("/api/me").session(gatedAdmin)).andExpect(status().isOk());
    assertThat(json(mvc.perform(get("/api/platform/organizations/deletions").session(root))).toString())
        .doesNotContain("Gated");
    mvc.perform(get("/api/platform/organizations/deletions/not-a-uuid").session(root))
        .andExpect(status().isNotFound());
    mvc.perform(post("/api/platform/organizations/deletions/" + java.util.UUID.randomUUID() + "/retry").session(root))
        .andExpect(status().isNotFound());
  }

  @Test
  void aDeletedOrganizationIsGoneAndTheOtherOneStays() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    String doomed = newOrganization(root, "Doomed org", "doomed-admin@doomed.example");
    var doomedAdmin = signIn("doomed-admin@doomed.example", "long-password-1");
    postJson(doomedAdmin, "/api/admin/users", "{\"name\":\"s\",\"email\":\"doomed-staff@doomed.example\","
        + "\"role\":\"STAFF\",\"password\":\"long-password-2\"}").andExpect(status().isCreated());
    var doomedStaff = signIn("doomed-staff@doomed.example", "long-password-2");
    String packet = upload(doomedStaff);
    awaitPacket(doomedStaff, packet);
    assertThat(web.dataDir().resolve(doomed)).isDirectory();
    var dana = signIn("dana@example.org", SEED);
    String danaPacket = upload(dana);
    awaitPacket(dana, danaPacket);

    JsonNode job = json(postJson(root, "/api/platform/organizations/delete", "{\"organizationName\":\"Doomed org\"}")
        .andExpect(status().isAccepted()));
    assertThat(job.get("orgId").asText()).isEqualTo(doomed);
    // Locked at once: its sessions end and its people can't sign in.
    mvc.perform(get("/api/packets").session(doomedStaff)).andExpect(status().isUnauthorized());
    assertThat(signInStatus("doomed-admin@doomed.example", "long-password-1")).isEqualTo(401);
    postJson(root, "/api/platform/organizations/delete", "{\"organizationName\":\"Doomed org\"}")
        .andExpect(status().is4xxClientError());

    JsonNode done = awaitJob(root, job.get("jobId").asText(), "DONE");
    assertThat(done.get("step").asText()).isEqualTo("DONE");
    assertThat(done.get("counts").get("packets").asLong()).isEqualTo(1);
    assertThat(done.get("counts").get("users").asLong()).isEqualTo(2);
    assertThat(done.get("counts").get("files").asLong()).isPositive();
    assertThat(done.get("usage").get(0).get("reviews").asLong()).isEqualTo(1);
    // The platform's view is the job's state and counts only: no names, emails, packets or documents (TI-07).
    List<String> fields = new ArrayList<>();
    done.fieldNames().forEachRemaining(fields::add);
    assertThat(fields).containsExactlyInAnyOrder("jobId", "orgId", "state", "step", "attempts", "requestedAt",
        "updatedAt", "finishedAt", "lastError", "counts", "usage");
    String all = json(mvc.perform(get("/api/platform/organizations/deletions").session(root))).toString();
    assertThat(all).contains(done.get("jobId").asText()).doesNotContain("Doomed", "doomed-admin", "doomed-staff",
        packet, "Riley", "application_form");

    assertThat(json(mvc.perform(get("/api/platform/organizations").session(root))).findValuesAsText("name"))
        .doesNotContain("Doomed org").contains("Test organization");
    assertThat(web.dataDir().resolve(doomed)).doesNotExist();
    assertThat(orgs.find(OrgId.of(doomed))).isEmpty();
    assertThat(signInStatus("doomed-staff@doomed.example", "long-password-2")).isEqualTo(401);
    mvc.perform(post("/api/platform/organizations/deletions/" + done.get("jobId").asText() + "/retry").session(root))
        .andExpect(status().isConflict());
    postJson(root, "/api/platform/organizations/delete", "{\"organizationName\":\"Doomed org\"}")
        .andExpect(status().isBadRequest());

    // The other organization keeps its packet, its file and its sessions.
    mvc.perform(get("/api/packets/" + danaPacket).session(dana)).andExpect(status().isOk());
    mvc.perform(get("/api/packets/" + danaPacket + "/documents/d1").session(dana)).andExpect(status().isOk());
  }

  /** The lifecycle gate alone (no job runs for this organization): DELETING locks it. */
  @Test
  void aDeletingOrganizationIsLocked() throws Exception {
    var root = signIn("platform-admin@example.org", "test-only-platform-admin");
    String locked = newOrganization(root, "Locked org", "locked-admin@locked.example");
    var admin = signIn("locked-admin@locked.example", "long-password-1");
    mvc.perform(get("/api/admin/users").session(admin)).andExpect(status().isOk());

    assertThat(orgs.markDeleting(OrgId.of(locked))).isTrue();

    mvc.perform(get("/api/admin/users").session(admin)).andExpect(status().isUnauthorized());
    assertThat(signInStatus("locked-admin@locked.example", "long-password-1")).isEqualTo(401);
    assertThatThrownBy(() -> packets.create(OrgId.of(locked), "library-card", Map.of(), Map.of(),
        List.of(new PacketService.Upload("a.md", "x".getBytes()))))
        .isInstanceOf(ConflictException.class).hasMessage(PacketService.ORGANIZATION_DELETED);
    // Everyone else is unaffected.
    mvc.perform(get("/api/admin/users").session(signIn("alex@example.org", SEED))).andExpect(status().isOk());
  }
}
