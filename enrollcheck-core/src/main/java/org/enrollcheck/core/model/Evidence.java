package org.enrollcheck.core.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/**
 * What a finding rests on (SPEC section 2). One of three forms; fields that don't apply are null:
 *
 * <ul>
 *   <li>a quote on a page of a document;
 *   <li>a named field of a document that is blank, such as an empty signature line, which has no
 *       text to quote ({@code page} is set when known);
 *   <li>for a MISSING finding, the packet's document list.
 * </ul>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Evidence(String documentId, Integer page, String quote, String field, List<String> packetDocuments) {

  public static Evidence quote(String documentId, int page, String quote) {
    Objects.requireNonNull(documentId, "documentId");
    Objects.requireNonNull(quote, "quote");
    return new Evidence(documentId, page, quote, null, null);
  }

  /** A field of the document that is blank, or that has no quotable text. {@code page} may be null. */
  public static Evidence field(String documentId, String field, Integer page) {
    Objects.requireNonNull(documentId, "documentId");
    Objects.requireNonNull(field, "field");
    return new Evidence(documentId, page, null, field, null);
  }

  public static Evidence absence(List<String> packetDocuments) {
    return new Evidence(null, null, null, null, List.copyOf(packetDocuments));
  }

  /** The document is not in the packet at all. */
  @JsonIgnore
  public boolean isAbsence() {
    return documentId == null;
  }

  /** Points at a blank field rather than quoting text. */
  @JsonIgnore
  public boolean isBlankField() {
    return documentId != null && quote == null;
  }
}
