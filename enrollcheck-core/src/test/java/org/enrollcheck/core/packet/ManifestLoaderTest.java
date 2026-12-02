package org.enrollcheck.core.packet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.enrollcheck.core.testkit.TestPdfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-01 (packet folder, malformed manifest rejected up front), FR-03 (asOfDate), FR-04 (pages). */
class ManifestLoaderTest {

  @TempDir Path dir;

  private void manifest(String json) throws Exception {
    Files.writeString(dir.resolve("manifest.json"), json);
  }

  @Test
  void loadsPdfTxtAndMdWithPageText() throws Exception {
    Files.writeString(dir.resolve("form.txt"), "page 1\fpage 2");
    Files.writeString(dir.resolve("note.md"), "# Note");
    TestPdfs.write(dir.resolve("id.pdf"), "Name: Alex Sample");
    manifest("""
        { "packetId": "p-1", "pluginId": "fake-permit", "asOfDate": "2026-09-01",
          "applicant": { "visitor": "yes", "age": 30 },
          "documents": [
            { "documentId": "d1", "type": "request_form", "file": "form.txt" },
            { "documentId": "d2", "type": "id_proof", "file": "id.pdf" },
            { "documentId": "d3", "type": "note", "file": "note.md" } ] }
        """);

    var packet = new ManifestLoader().load(dir);

    assertThat(packet.packetId()).isEqualTo("p-1");
    assertThat(packet.asOfDate()).isEqualTo(LocalDate.of(2026, 9, 1));
    assertThat(packet.attributes()).containsEntry("visitor", "yes").containsEntry("age", "30");
    assertThat(packet.document("d1").orElseThrow().pages()).hasSize(2);
    assertThat(packet.document("d2").orElseThrow().pages().get(0).text()).contains("Alex Sample");
  }

  @Test
  void malformedJsonIsRejected() throws Exception {
    manifest("{ not json");
    assertThatThrownBy(() -> new ManifestLoader().load(dir))
        .isInstanceOf(PacketValidationException.class)
        .hasMessageContaining("not valid JSON");
  }

  @Test
  void missingManifestIsRejected() {
    assertThatThrownBy(() -> new ManifestLoader().load(dir))
        .isInstanceOf(PacketValidationException.class)
        .hasMessageContaining("no manifest.json");
  }

  @Test
  void reportsEveryProblemAtOnce() throws Exception {
    Files.writeString(dir.resolve("a.docx"), "x");
    manifest("""
        { "pluginId": "", "asOfDate": "09/01/2026",
          "documents": [
            { "documentId": "d1", "type": "t", "file": "missing.txt" },
            { "documentId": "d1", "type": "t", "file": "a.docx" },
            { "documentId": "d3", "type": "t", "file": "../outside.txt" },
            { "documentId": "d4", "file": "x.txt" } ] }
        """);

    assertThatThrownBy(() -> new ManifestLoader().load(dir))
        .isInstanceOfSatisfying(PacketValidationException.class, e -> assertThat(e.problems())
            .anyMatch(p -> p.startsWith("packetId is required"))
            .anyMatch(p -> p.startsWith("pluginId is required"))
            .anyMatch(p -> p.startsWith("asOfDate is not an ISO date"))
            .anyMatch(p -> p.contains("documents[0].file does not exist"))
            .anyMatch(p -> p.contains("documents[1].documentId is a duplicate"))
            .anyMatch(p -> p.contains("documents[2].file points outside the packet folder"))
            .anyMatch(p -> p.contains("documents[3].type is required")));
  }

  @Test
  void emptyDocumentListIsRejected() throws Exception {
    manifest("""
        { "packetId": "p", "pluginId": "x", "asOfDate": "2026-09-01", "documents": [] }
        """);
    assertThatThrownBy(() -> new ManifestLoader().load(dir))
        .hasMessageContaining("documents must list at least one document");
  }

  @Test
  void unsupportedFileTypeIsRejected() throws Exception {
    Files.writeString(dir.resolve("scan.png"), "x");
    manifest("""
        { "packetId": "p", "pluginId": "x", "asOfDate": "2026-09-01",
          "documents": [ { "documentId": "d1", "type": "t", "file": "scan.png" } ] }
        """);
    assertThatThrownBy(() -> new ManifestLoader().load(dir))
        .hasMessageContaining("unsupported type");
  }
}
