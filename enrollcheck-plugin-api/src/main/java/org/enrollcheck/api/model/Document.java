package org.enrollcheck.api.model;

import java.util.List;
import java.util.Objects;

/**
 * One file in a packet, with its declared type and extracted page text. A declared type of {@link #UNTAGGED}
 * means staff left the type open (UI-03): the checks then use the type the Reviewer recorded for it.
 */
public record Document(String documentId, String declaredType, String file, List<Page> pages) {

  /** The declared type of a document nobody tagged (api 1.2). */
  public static final String UNTAGGED = "untagged";

  public Document {
    Objects.requireNonNull(documentId, "documentId");
    Objects.requireNonNull(declaredType, "declaredType");
    Objects.requireNonNull(file, "file");
    pages = List.copyOf(pages);
  }

  public boolean isUntagged() {
    return UNTAGGED.equals(declaredType);
  }

  /** The page with the given number, or null if the document has no such page. */
  public Page page(int number) {
    return pages.stream().filter(p -> p.number() == number).findFirst().orElse(null);
  }
}
