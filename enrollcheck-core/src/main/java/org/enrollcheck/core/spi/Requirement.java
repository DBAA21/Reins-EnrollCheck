package org.enrollcheck.core.spi;

import java.util.List;
import java.util.Objects;

/** A condition a packet must meet, declared in requirements.yaml (SPEC section 4). */
public record Requirement(
    String id,
    String description,
    String documentType,
    AppliesWhen appliesWhen,
    List<CheckSpec> checks,
    List<String> citations) {

  public Requirement {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(documentType, "documentType");
    Objects.requireNonNull(appliesWhen, "appliesWhen");
    checks = List.copyOf(checks);
    citations = List.copyOf(citations);
  }
}
