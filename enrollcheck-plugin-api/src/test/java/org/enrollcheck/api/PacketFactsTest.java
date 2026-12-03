package org.enrollcheck.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.api.model.Page;
import org.junit.jupiter.api.Test;

/** UI-03: documentsOfType counts untagged documents by the Reviewer's type; a declared type always wins. */
class PacketFactsTest {

  private static Document doc(String id, String type) {
    return new Document(id, type, id + ".txt", List.of(new Page(1, "text")));
  }

  private static ExtractedDocument recorded(String id, String type) {
    return new ExtractedDocument(id, type, Map.of());
  }

  @Test
  void untaggedDocumentsCountAsTheRecordedTypeAndDeclaredTypesWin() {
    var packet = new Packet("p", "x", LocalDate.of(2026, 9, 1), Map.of(),
        List.of(doc("d1", "form"), doc("d2", Document.UNTAGGED), doc("d3", Document.UNTAGGED)));
    var facts = new PacketFacts(packet, Map.of(
        "d1", recorded("d1", "proof"),       // declared form: the Reviewer's "proof" is ignored
        "d2", recorded("d2", "proof"),
        "d3", recorded("d3", "unknown")));

    assertThat(facts.documentsOfType("form")).extracting(Document::documentId).containsExactly("d1");
    assertThat(facts.documentsOfType("proof")).extracting(Document::documentId).containsExactly("d2");
    assertThat(facts.documentsOfType(Document.UNTAGGED)).extracting(Document::documentId).containsExactly("d2", "d3");
    assertThat(PacketFacts.withoutExtraction(packet).documentsOfType("proof")).isEmpty();
  }
}
