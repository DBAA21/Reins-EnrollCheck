package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.enrollcheck.core.util.Json;
import org.enrollcheck.core.verify.CitationCheck;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** The document viewer API (SPEC section 4): pages with highlights and sensitive ranges, and the original file. */
@SpringBootTest
@AutoConfigureMockMvc
@WithOrgUser
class DocumentApiTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
    r.add("enrollcheck.web.llm", () -> "fake");
  }

  @Autowired MockMvc mvc;

  static final Path DAYCARE = Path.of("..", "plugin-daycare-ma", "samples", "complete");
  static final Path ONBOARDING = Path.of("..", "plugin-onboarding-ma", "samples", "missing-i9");

  private JsonNode json(ResultActions r) throws Exception {
    return Json.mapper().readTree(r.andReturn().getResponse().getContentAsString());
  }

  /** Uploads a sample folder with the applicant answers given and the types from its manifest.json. */
  private String upload(String pluginId, Path sample, String applicant) throws Exception {
    var manifest = Json.mapper().readTree(sample.resolve("manifest.json").toFile());
    var b = multipart("/api/packets").param("pluginId", pluginId)
        .param("applicant", applicant == null ? manifest.get("applicant").toString() : applicant);
    var types = Json.mapper().createObjectNode();
    for (JsonNode d : manifest.get("documents")) {
      String file = d.get("file").asText();
      b.file(new MockMultipartFile("files", file, "text/markdown", Files.readAllBytes(sample.resolve(file))));
      types.put(file, d.get("type").asText());
    }
    b.param("documentTypes", types.toString());
    return json(mvc.perform(b).andExpect(status().isAccepted())).get("packetId").asText();
  }

  private JsonNode await(String packetId, Set<String> statuses) throws Exception {
    Instant until = Instant.now().plus(Duration.ofSeconds(30));
    while (Instant.now().isBefore(until)) {
      JsonNode p = json(mvc.perform(get("/api/packets/" + packetId)).andExpect(status().isOk()));
      if (statuses.contains(p.get("status").asText())) {
        return p;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("packet " + packetId + " did not reach " + statuses + " in 30 s");
  }

  private static final String DAYCARE_APPLICANT = "{\"childName\":\"Jordan Avery Sample\","
      + "\"childDateOfBirth\":\"2023-05-17\",\"enrollmentStartDate\":\"2026-09-08\",\"parentName\":\"Casey Sample\","
      + "\"parentEmail\":\"casey@example.org\"}";

  @Test
  void pagesCarryTheTextTheHighlightsAndTheSensitiveRanges() throws Exception {
    String id = upload("daycare-ma", DAYCARE, DAYCARE_APPLICANT);
    JsonNode p = await(id, Set.of("DONE", "NEEDS_APPROVAL", "FAILED"));
    assertThat(p.get("status").asText()).isNotEqualTo("FAILED");

    JsonNode doc = json(mvc.perform(get("/api/packets/" + id + "/documents/d1/pages")).andExpect(status().isOk()));
    assertThat(doc.get("documentId").asText()).isEqualTo("d1");
    assertThat(doc.get("typeId").asText()).isEqualTo("emergency-contacts");
    assertThat(doc.get("label").asText()).isNotBlank();
    assertThat(doc.get("fileName").asText()).isEqualTo("face_sheet.md");
    JsonNode page = doc.get("pages").get(0);
    assertThat(page.get("number").asInt()).isEqualTo(1);
    String text = page.get("text").asText();
    assertThat(text).contains("Date of birth: 2023-05-17");

    // FR-29: the date of birth is flagged as a range the browser hides; the text itself is what the review read.
    List<String> dobs = new java.util.ArrayList<>();
    for (JsonNode s : page.get("sensitive")) {
      assertThat(s.get("kind").asText()).isEqualTo("dob");
      dobs.add(text.substring(s.get("start").asInt(), s.get("end").asInt()));
    }
    assertThat(dobs).isNotEmpty().allMatch("2023-05-17"::equals);

    // A document type with health fields (the plugin marks them) is hidden whole, whatever was extracted.
    JsonNode health = json(mvc.perform(get("/api/packets/" + id + "/documents/d2/pages")).andExpect(status().isOk()));
    assertThat(health.get("typeId").asText()).isEqualTo("immunization-record");
    JsonNode hp = health.get("pages").get(0);
    assertThat(hp.get("sensitive")).hasSize(1);
    assertThat(hp.get("sensitive").get(0).get("kind").asText()).isEqualTo("health");
    assertThat(hp.get("sensitive").get(0).get("start").asInt()).isZero();
    assertThat(hp.get("sensitive").get(0).get("end").asInt()).isEqualTo(hp.get("text").asText().length());

    // Every highlight covers its finding's quote on that page.
    for (JsonNode d : p.get("documents")) {
      String docId = d.get("documentId").asText();
      JsonNode view = json(mvc.perform(get("/api/packets/" + id + "/documents/" + docId + "/pages")));
      for (JsonNode pg : view.get("pages")) {
        for (JsonNode h : pg.get("highlights")) {
          String covered = pg.get("text").asText().substring(h.get("start").asInt(), h.get("end").asInt());
          JsonNode finding = null;
          for (JsonNode f : p.get("findings")) {
            if (f.get("findingId").asText().equals(h.get("findingId").asText())) {
              finding = f;
            }
          }
          assertThat(finding).isNotNull();
          List<String> quotes = finding.get("evidence").findValuesAsText("quote");
          assertThat(quotes.stream().map(CitationCheck::normalize)).contains(CitationCheck.normalize(covered));
        }
      }
    }
  }

  @Test
  void theOriginalFileOpensOnceTheReviewHasFinishedAndTheOpeningIsLogged() throws Exception {
    String id = upload("daycare-ma", DAYCARE, DAYCARE_APPLICANT);
    JsonNode p = await(id, Set.of("DONE", "NEEDS_APPROVAL", "FAILED"));
    assertThat(p.get("status").asText()).as("the complete sample needs no request").isEqualTo("DONE");

    var r = mvc.perform(get("/api/packets/" + id + "/documents/d1")).andExpect(status().isOk()).andReturn()
        .getResponse();
    assertThat(r.getContentAsByteArray()).isEqualTo(Files.readAllBytes(DAYCARE.resolve("face_sheet.md")));
    assertThat(r.getContentType()).startsWith("text/markdown");
    // DR-13: the original is served as a download.
    assertThat(r.getHeader("Content-Disposition")).startsWith("attachment").contains("face_sheet.md");
    assertThat(r.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");

    JsonNode audit = json(mvc.perform(get("/api/packets/" + id + "/audit")).andExpect(status().isOk()));
    JsonNode reveal = null;
    for (JsonNode e : audit) {
      if (e.get("eventType").asText().equals("VALUE_REVEALED")) {
        reveal = e;
      }
    }
    assertThat(reveal).as("the opening is in the audit log").isNotNull();
    assertThat(reveal.get("user").asText()).isEqualTo("dana");
    assertThat(reveal.get("payload").get("field").asText()).isEqualTo("document:d1");
  }

  /**
   * Hand-off mode (owner decision): while a request waits the review has finished (its report is saved), so the
   * original opens, as a download, and the opening is logged.
   */
  @Test
  void theOriginalFileOpensWhileARequestWaitsAndTheOpeningIsLogged() throws Exception {
    String id = upload("daycare-ma", Path.of("..", "plugin-daycare-ma", "samples", "missing-exam"), DAYCARE_APPLICANT);
    JsonNode p = await(id, Set.of("DONE", "NEEDS_APPROVAL", "FAILED"));
    assertThat(p.get("status").asText()).as("a missing document waits for a request's approval")
        .isEqualTo("NEEDS_APPROVAL");
    var r = mvc.perform(get("/api/packets/" + id + "/documents/d1")).andExpect(status().isOk()).andReturn()
        .getResponse();
    assertThat(r.getHeader("Content-Disposition")).startsWith("attachment");
    JsonNode audit = json(mvc.perform(get("/api/packets/" + id + "/audit")).andExpect(status().isOk()));
    JsonNode last = audit.get(audit.size() - 1);
    assertThat(last.get("eventType").asText()).isEqualTo("VALUE_REVEALED");
    assertThat(last.get("payload").get("field").asText()).isEqualTo("document:d1");
    // The pages are readable meanwhile; they hide sensitive values themselves.
    mvc.perform(get("/api/packets/" + id + "/documents/d1/pages")).andExpect(status().isOk());
  }

  @Test
  void anUnknownPacketOrDocumentIsNotFound() throws Exception {
    mvc.perform(get("/api/packets/p-nope/documents/d1/pages")).andExpect(status().isNotFound());
    mvc.perform(get("/api/packets/p-nope/documents/d1")).andExpect(status().isNotFound());
    String id = upload("daycare-ma", DAYCARE, DAYCARE_APPLICANT);
    await(id, Set.of("DONE", "NEEDS_APPROVAL", "FAILED"));
    mvc.perform(get("/api/packets/" + id + "/documents/d9/pages")).andExpect(status().isNotFound());
    mvc.perform(get("/api/packets/" + id + "/documents/d9")).andExpect(status().isNotFound());
    // An encoded path never reaches a file: the request firewall or the manifest lookup refuses it.
    mvc.perform(get("/api/packets/" + id + "/documents/..%2Fpacket.json")).andExpect(status().is4xxClientError());
  }

  @Test
  @WithAnonymousUser
  void signedOutCallersGetNothing() throws Exception {
    mvc.perform(get("/api/packets/p-any/documents/d1")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/packets/p-any/documents/d1/pages")).andExpect(status().isUnauthorized());
  }

  @Test
  void theSecondPluginsDocumentsOpenTheSameWay() throws Exception {
    String id = upload("onboarding-ma", ONBOARDING, null);
    JsonNode p = await(id, Set.of("DONE", "NEEDS_APPROVAL", "FAILED"));
    assertThat(p.get("status").asText()).isNotEqualTo("FAILED");
    String first = p.get("documents").get(0).get("documentId").asText();
    JsonNode doc = json(mvc.perform(get("/api/packets/" + id + "/documents/" + first + "/pages"))
        .andExpect(status().isOk()));
    assertThat(doc.get("label").asText()).isNotBlank();
    String original = Files.readString(ONBOARDING.resolve(doc.get("fileName").asText()), StandardCharsets.UTF_8);
    assertThat(CitationCheck.normalize(doc.get("pages").get(0).get("text").asText()))
        .isEqualTo(CitationCheck.normalize(original));
  }
}
