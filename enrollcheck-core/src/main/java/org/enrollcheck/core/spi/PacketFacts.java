package org.enrollcheck.core.spi;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.Packet;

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

  public List<Document> documentsOfType(String documentType) {
    return packet.documentsOfType(documentType);
  }

  public Optional<ExtractedDocument> fields(String documentId) {
    return Optional.ofNullable(extracted.get(documentId));
  }
}
