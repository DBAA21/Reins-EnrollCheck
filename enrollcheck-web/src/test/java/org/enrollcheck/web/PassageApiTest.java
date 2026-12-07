package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * UI-14, KL-02, review finding 4: the citation panel resolves an organization policy passage only in its own
 * organization; anyone else gets the same answer as for a passage that doesn't exist; the organization's own removed
 * document says it was removed; shared regulations say they are shared.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class PassageApiTest {

  static final String PASSAGE = "/api/plugins/{pluginId}/passages/{chunkId}";

  @Autowired MockMvc mvc;

  @Test
  void aPolicyPassageResolvesOnlyInItsOwnOrganization() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var own = k.organization("Passage org own", "pat@passage-own.example");
    var other = k.organization("Passage org other", "oli@passage-other.example");
    String chunk = k.readyPolicy(own, "library-card", "front desk.md", "# Front desk\nCards are stamped.\n\nTwice.");

    var view = json(mvc.perform(get(PASSAGE, "library-card", chunk).session(own)).andExpect(status().isOk()));
    assertThat(view.get("scope").asText()).isEqualTo("ORG");
    assertThat(view.get("source").asText()).isEqualTo("front desk.md");
    assertThat(view.get("sectionLabel").asText()).isEqualTo("Front desk");
    assertThat(view.get("paragraphs")).hasSize(2);
    assertThat(view.get("whyApplies").asText()).isEqualTo("This is your organization's own policy.");

    String madeUp = "policy:" + UUID.randomUUID() + "#1";
    String unknown = json(mvc.perform(get(PASSAGE, "library-card", madeUp).session(own))
        .andExpect(status().isNotFound())).get("message").asText();
    assertThat(unknown).isEqualTo("This checklist has no rule passage " + madeUp + ".");
    // No existence oracle: another organization's real id reads like a made-up one.
    assertThat(json(mvc.perform(get(PASSAGE, "library-card", chunk).session(other)).andExpect(status().isNotFound()))
        .get("message").asText()).isEqualTo(unknown.replace(madeUp, chunk));
    // The same document under another checklist doesn't resolve either.
    mvc.perform(get(PASSAGE, "onboarding-ma", chunk).session(own)).andExpect(status().isNotFound());

    String documentId = chunk.substring("policy:".length(), chunk.indexOf('#'));
    mvc.perform(delete("/api/admin/knowledge/" + documentId).session(own)).andExpect(status().isNoContent());
    assertThat(json(mvc.perform(get(PASSAGE, "library-card", chunk).session(own)).andExpect(status().isNotFound()))
        .get("message").asText()).isEqualTo("This policy document was removed.");
    assertThat(json(mvc.perform(get(PASSAGE, "library-card", chunk).session(other)).andExpect(status().isNotFound()))
        .get("message").asText()).isEqualTo(unknown.replace(madeUp, chunk));
  }

  @Test
  void aDocumentThatIsNotReadyHasNoPassagesToShow() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var own = k.organization("Passage org failed", "fay@passage-failed.example");
    var out = new ByteArrayOutputStream();
    try (PDDocument pdf = new PDDocument()) {
      pdf.addPage(new PDPage());
      pdf.save(out);
    }
    String id = json(mvc.perform(multipart("/api/admin/knowledge").session(own)
            .file(new MockMultipartFile("files", "scan.pdf", "application/pdf", out.toByteArray()))
            .param("pluginId", "library-card")).andExpect(status().isAccepted())).get(0).get("documentId").asText();
    k.awaitDocument(own, id, "FAILED");
    String chunk = "policy:" + id + "#1";
    assertThat(json(mvc.perform(get(PASSAGE, "library-card", chunk).session(own)).andExpect(status().isNotFound()))
        .get("message").asText()).isEqualTo("This checklist has no rule passage " + chunk + ".");
  }

  @Test
  void aSharedRegulationSaysItIsShared() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var dana = k.signIn("dana@example.org", KnowledgeTestSupport.SEED);
    var view = json(mvc.perform(get(PASSAGE, "library-card", "library-card-policy#2-proof-of-address").session(dana))
        .andExpect(status().isOk()));
    assertThat(view.get("scope").asText()).isEqualTo("SHARED");
  }
}
