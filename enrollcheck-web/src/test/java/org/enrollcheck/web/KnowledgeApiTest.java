package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * KL-01, KL-02, DR-12, DR-13 and review findings 8 and 9: the Org admin's knowledge API. Uploads are checked before
 * anything is stored (only PDF, TXT and MD; content check; the scanner on every file; an installed, enabled
 * checklist), all or nothing, answered at once; indexing failures read as plain sentences; removed documents leave
 * the list at once; only Org admins reach it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class KnowledgeApiTest {

  /** A scanner that refuses any file whose name says it is infected. */
  @TestConfiguration
  static class Scanner {
    @Bean
    @Primary
    UploadScanner refusingScanner() {
      return (name, content) -> name.contains("infected") ? Optional.of(name + " was refused by the virus scan.")
          : Optional.empty();
    }
  }

  @Autowired MockMvc mvc;

  static MockMultipartFile file(String name, byte[] content) {
    return new MockMultipartFile("files", name, "application/octet-stream", content);
  }

  static MockMultipartFile text(String name, String content) {
    return file(name, content.getBytes(StandardCharsets.UTF_8));
  }

  JsonNode refused(MockHttpSession s, String pluginId, MockMultipartFile... files) throws Exception {
    var req = multipart("/api/admin/knowledge").session(s);
    for (var f : files) {
      req.file(f);
    }
    if (pluginId != null) {
      req.param("pluginId", pluginId);
    }
    return json(mvc.perform(req).andExpect(status().isBadRequest()));
  }

  int listed(MockHttpSession s) throws Exception {
    return json(mvc.perform(get("/api/admin/knowledge").session(s)).andExpect(status().isOk())).size();
  }

  @Test
  void anUploadIsQueuedAtOnceThenIndexedAndRemovable() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var admin = k.organization("Knowledge org one", "kim@knowledge-one.example");
    JsonNode up = json(k.uploadPolicy(admin, "library-card", "desk rules.md", "# Desk\nCards are stamped.\n\n## Fees\nNo fees.")
        .andExpect(status().isAccepted()));
    JsonNode doc = up.get(0);
    assertThat(doc.get("status").asText()).isEqualTo("QUEUED");
    assertThat(doc.get("fileName").asText()).isEqualTo("desk rules.md");
    assertThat(doc.get("uploadedBy").asText()).isEqualTo("admin");
    assertThat(doc.get("sizeBytes").asLong()).isPositive();
    assertThat(doc.has("passageCount")).isTrue();
    assertThat(doc.has("error")).isFalse();
    String id = doc.get("documentId").asText();

    JsonNode ready = k.awaitDocument(admin, id, "READY");
    assertThat(ready.get("passageCount").asInt()).isEqualTo(2);
    JsonNode passages = json(mvc.perform(get("/api/admin/knowledge/passages").param("pluginId", "library-card")
        .session(admin)).andExpect(status().isOk()));
    assertThat(passages).hasSize(2);
    assertThat(passages.get(0).get("chunkId").asText()).isEqualTo("policy:" + id + "#1");
    assertThat(passages.get(0).get("sectionLabel").asText()).isEqualTo("Desk");
    assertThat(passages.get(0).get("preview").asText()).isEqualTo("Cards are stamped.");
    assertThat(json(mvc.perform(get("/api/admin/knowledge/passages").param("pluginId", "onboarding-ma")
        .session(admin)))).isEmpty();

    mvc.perform(delete("/api/admin/knowledge/" + id).session(admin)).andExpect(status().isNoContent());
    // Review finding 8: REMOVING and REMOVED never show in the list; the passages are gone at once.
    assertThat(json(mvc.perform(get("/api/admin/knowledge").session(admin))).findValuesAsText("documentId"))
        .doesNotContain(id);
    assertThat(json(mvc.perform(get("/api/admin/knowledge/passages").param("pluginId", "library-card")
        .session(admin)))).isEmpty();
    mvc.perform(delete("/api/admin/knowledge/" + id).session(admin)).andExpect(status().isNotFound());
    mvc.perform(delete("/api/admin/knowledge/not-a-document").session(admin)).andExpect(status().isNotFound());
  }

  /**
   * KL-04, owner decision 15: a policy an organization requirement change cites can't be removed (409, naming the
   * change and its checklist and pointing to Admin → Requirements); once the change is undone, it can.
   */
  @Test
  void removingACitedPolicyIs409UntilTheChangeIsUndone() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var admin = k.organization("Knowledge org cited", "kit@knowledge-cited.example");
    String chunk = k.readyPolicy(admin, "library-card", "desk rules.md", "# Desk\nTwo proofs of address.");
    String doc = chunk.substring("policy:".length(), chunk.indexOf('#'));
    String change = json(mvc.perform(post("/api/admin/requirements").session(admin).contentType("application/json")
        .content("{\"type\":\"ADD\",\"pluginId\":\"library-card\",\"description\":\"A second proof of address\","
            + "\"documentType\":\"proof_of_address\",\"policyChunkId\":\"" + chunk + "\"}"))
        .andExpect(status().isCreated())).get("overrideId").asText();

    JsonNode refused = json(mvc.perform(delete("/api/admin/knowledge/" + doc).session(admin))
        .andExpect(status().isConflict()));
    assertThat(refused.get("message").asText()).isEqualTo("This policy is cited by your requirement change ORG-1 on "
        + "Library card application (example). Undo or remove that change in Admin → Requirements first.");
    assertThat(json(mvc.perform(get("/api/admin/knowledge").session(admin))).findValuesAsText("documentId"))
        .as("still listed").contains(doc);

    mvc.perform(delete("/api/admin/requirements/" + change).session(admin)).andExpect(status().isNoContent());
    mvc.perform(delete("/api/admin/knowledge/" + doc).session(admin)).andExpect(status().isNoContent());
  }

  @Test
  void aPdfWithoutTextFailsWithAPlainSentence() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var admin = k.organization("Knowledge org two", "kai@knowledge-two.example");
    var out = new ByteArrayOutputStream();
    try (PDDocument pdf = new PDDocument()) {
      pdf.addPage(new PDPage());
      pdf.save(out);
    }
    String id = json(mvc.perform(multipart("/api/admin/knowledge").session(admin)
            .file(file("scan.pdf", out.toByteArray())).param("pluginId", "library-card"))
        .andExpect(status().isAccepted())).get(0).get("documentId").asText();
    JsonNode failed = k.awaitDocument(admin, id, "FAILED");
    assertThat(failed.get("error").asText()).isEqualTo("No text could be read from this file. A scanned PDF needs a "
        + "text layer.");
  }

  @Test
  void uploadsAreCheckedAllOrNothingBeforeAnythingIsStored() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var admin = k.organization("Knowledge org three", "kit@knowledge-three.example");
    int before = listed(admin);

    assertThat(refused(admin, "library-card", text("good.md", "# Fine\ntext"), file("bundle.zip", "PK\3\4x".getBytes()))
        .get("message").asText()).isEqualTo("bundle.zip can't be used: policy documents must be PDF, TXT or MD files.");
    assertThat(refused(admin, "library-card", text("rules.docx", "x")).get("message").asText())
        .isEqualTo("rules.docx can't be used: policy documents must be PDF, TXT or MD files.");
    assertThat(refused(admin, "library-card", file("fake.pdf", new byte[] {0x7F, 'E', 'L', 'F', 1, 2})).get("message")
        .asText()).isEqualTo("fake.pdf can't be used: it is a program, not a document.");
    assertThat(refused(admin, "library-card", file("notes.pdf", "plain words".getBytes())).get("message").asText())
        .isEqualTo("notes.pdf can't be used: it is named .pdf but is not a PDF file.");
    assertThat(refused(admin, "library-card", text("empty.md", "")).get("message").asText()).isEqualTo("empty.md is empty.");
    assertThat(refused(admin, "library-card", text("good.md", "# Fine\ntext"), text("infected.md", "x")).get("message")
        .asText()).isEqualTo("infected.md was refused by the virus scan.");
    assertThat(refused(admin, "library-card").get("message").asText()).isEqualTo("Add at least one document.");
    assertThat(refused(admin, null, text("good.md", "x")).get("message").asText())
        .isEqualTo("Choose one of the installed checklists.");
    assertThat(refused(admin, "no-such-checklist", text("good.md", "x")).get("message").asText())
        .isEqualTo("Choose one of the installed checklists.");

    mvc.perform(put("/api/admin/plugins/library-card").session(admin).contentType("application/json")
        .content("{\"enabled\":false}")).andExpect(status().isOk());
    assertThat(refused(admin, "library-card", text("good.md", "x")).get("message").asText()).isEqualTo(
        "That checklist isn't turned on for your organization. Ask an Org admin to turn it on in Admin → Checklists.");

    assertThat(listed(admin)).as("nothing stored from any refused upload").isEqualTo(before);
  }

  @Test
  void onlyOrgAdminsReachTheKnowledgeApi() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var dana = k.signIn("dana@example.org", KnowledgeTestSupport.SEED);
    var root = k.signIn("platform-admin@example.org", "test-only-platform-admin");
    for (var s : new MockHttpSession[] {dana, root}) {
      mvc.perform(get("/api/admin/knowledge").session(s)).andExpect(status().isForbidden());
      mvc.perform(get("/api/admin/knowledge/passages").param("pluginId", "library-card").session(s))
          .andExpect(status().isForbidden());
      mvc.perform(multipart("/api/admin/knowledge").file(text("a.md", "x")).param("pluginId", "library-card")
          .session(s)).andExpect(status().isForbidden());
      mvc.perform(delete("/api/admin/knowledge/00000000-0000-0000-0000-000000000001").session(s))
          .andExpect(status().isForbidden());
    }
    var alex = k.signIn("alex@example.org", KnowledgeTestSupport.SEED);
    mvc.perform(get("/api/admin/knowledge/passages").session(alex)).andExpect(status().isNotFound());
  }
}
