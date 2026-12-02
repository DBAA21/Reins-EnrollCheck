package org.enrollcheck.core.model;

import java.util.List;
import java.util.Objects;

/** One file in a packet, with its declared type and extracted page text. */
public record Document(String documentId, String declaredType, String file, List<Page> pages) {
  public Document {
    Objects.requireNonNull(documentId, "documentId");
    Objects.requireNonNull(declaredType, "declaredType");
    Objects.requireNonNull(file, "file");
    pages = List.copyOf(pages);
  }

  /** The page with the given number, or null if the document has no such page. */
  public Page page(int number) {
    return pages.stream().filter(p -> p.number() == number).findFirst().orElse(null);
  }
}
