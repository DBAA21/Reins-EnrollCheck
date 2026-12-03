package org.enrollcheck.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Packet;

/** What rules see: the packet, the extracted fields per document, and the asOfDate (FR-03). */
public record PacketFacts(Packet packet, Map<String, ExtractedDocument> extracted) {

  public PacketFacts {
    Objects.requireNonNull(packet, "packet");
    extracted = Map.copyOf(extracted);
  }

  public static PacketFacts withoutExtraction(Packet packet) {
    return new PacketFacts(packet, Map.of());
  }

  public LocalDate asOfDate() {
    return packet.asOfDate();
  }

  public Optional<String> attribute(String name) {
    return Optional.ofNullable(packet.attributes().get(name));
  }

  /**
   * The packet's documents of this type: those declared with it, and untagged ones (UI-03) the Reviewer recorded
   * as this type. A declared type always wins; the Reviewer's reading only fills in what staff left open.
   */
  public List<Document> documentsOfType(String documentType) {
    return packet.documents().stream()
        .filter(d -> d.declaredType().equals(documentType)
            || d.isUntagged() && fields(d.documentId()).map(e -> e.documentType().equals(documentType)).orElse(false))
        .toList();
  }

  public Optional<ExtractedDocument> fields(String documentId) {
    return Optional.ofNullable(extracted.get(documentId));
  }
}
