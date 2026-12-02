package org.enrollcheck.core.spi;

import java.util.List;
import java.util.Objects;

/** A plugin-defined document type and the fields the Reviewer must extract from it. */
public record DocumentTypeDef(String id, String label, List<String> fields) {
  public DocumentTypeDef {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(label, "label");
    fields = List.copyOf(fields);
  }
}
