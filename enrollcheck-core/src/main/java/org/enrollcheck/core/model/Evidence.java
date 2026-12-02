package org.enrollcheck.core.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * What a finding rests on: a quote on a page of a document, or, for a MISSING finding, the
 * packet's document list (SPEC section 2). Fields that don't apply are null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Evidence(String documentId, Integer page, String quote, List<String> packetDocuments) {

  public static Evidence quote(String documentId, int page, String quote) {
    Objects.requireNonNull(documentId, "documentId");
    Objects.requireNonNull(quote, "quote");
    return new Evidence(documentId, page, quote, null);
  }

  public static Evidence absence(List<String> packetDocuments) {
    return new Evidence(null, null, null, List.copyOf(packetDocuments));
  }

  @JsonIgnore
  public boolean isAbsence() {
    return quote == null;
  }
}
