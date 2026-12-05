package org.enrollcheck.core.packet;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.api.model.Page;

/**
 * Builds a packet from documents held in memory (an upload, or files read back from a FileStore), extracting text per
 * page (FR-04) with the same checks as {@link ManifestLoader}: at least one document, unique ids, a supported type
 * and readable content. Every problem is reported at once, before any session or LLM call (FR-01).
 */
public final class PacketAssembler {

  /** One document's content and how the packet names it. */
  public record DocumentContent(String documentId, String type, String fileName, byte[] content) {}

  private PacketAssembler() {}

  public static Packet assemble(String packetId, String pluginId, LocalDate asOfDate, Map<String, String> attributes,
      List<DocumentContent> documents) throws PacketValidationException {
    List<String> problems = new ArrayList<>();
    List<Document> out = new ArrayList<>();
    if (documents.isEmpty()) {
      problems.add("documents must list at least one document");
    }
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < documents.size(); i++) {
      var d = documents.get(i);
      String path = "documents[" + i + "]";
      if (!ids.add(d.documentId())) {
        problems.add(path + ".documentId is a duplicate: " + d.documentId());
        continue;
      }
      var extractor = TextExtractors.forName(d.fileName());
      if (extractor.isEmpty()) {
        problems.add(path + ".file has an unsupported type (use .pdf, .txt or .md): " + d.fileName());
        continue;
      }
      try {
        List<Page> pages = extractor.get().extract(d.content());
        out.add(new Document(d.documentId(), d.type(), d.fileName(), pages));
      } catch (IOException | RuntimeException e) {
        problems.add(path + ".file could not be read: " + d.fileName() + " (" + e.getMessage() + ")");
      }
    }
    if (!problems.isEmpty()) {
      throw new PacketValidationException(problems);
    }
    return new Packet(packetId, pluginId, asOfDate, attributes, out);
  }
}
