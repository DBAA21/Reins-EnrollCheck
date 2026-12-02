package org.enrollcheck.core.model;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One applicant's documents plus the manifest values. All date logic uses {@link #asOfDate()},
 * never the system clock (FR-03).
 */
public record Packet(
    String packetId,
    String pluginId,
    LocalDate asOfDate,
    Map<String, String> attributes,
    List<Document> documents) {

  public Packet {
    Objects.requireNonNull(packetId, "packetId");
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(asOfDate, "asOfDate");
    attributes = Map.copyOf(attributes);
    documents = List.copyOf(documents);
  }

  public List<Document> documentsOfType(String documentType) {
    return documents.stream().filter(d -> d.declaredType().equals(documentType)).toList();
  }

  public Optional<Document> document(String documentId) {
    return documents.stream().filter(d -> d.documentId().equals(documentId)).findFirst();
  }

  public List<String> documentIds() {
    return documents.stream().map(Document::documentId).toList();
  }
}
