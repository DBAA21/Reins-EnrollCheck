package org.enrollcheck.core.spi;

import java.util.Map;
import java.util.Objects;

/** The fields extracted from one document. */
public record ExtractedDocument(String documentId, String documentType, Map<String, ExtractedField> fields) {
  public ExtractedDocument {
    Objects.requireNonNull(documentId, "documentId");
    Objects.requireNonNull(documentType, "documentType");
    fields = Map.copyOf(fields);
  }
}
