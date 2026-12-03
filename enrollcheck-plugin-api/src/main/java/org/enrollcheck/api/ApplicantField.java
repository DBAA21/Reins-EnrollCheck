package org.enrollcheck.api;

import java.util.List;
import java.util.Objects;

/**
 * One field of the upload form, declared by the plugin in requirements.yaml (SPEC section 2, UI-01). The
 * web app builds its applicant form from these and writes the answers into manifest.json's applicant
 * attributes under {@code id}, where appliesWhen conditions and checks can read them.
 */
public record ApplicantField(String id, String label, Type type, boolean required, List<String> options) {

  /** Form control types. {@code CHOICE} needs at least one option; the others take none. */
  public enum Type {
    TEXT,
    DATE,
    CHOICE,
    EMAIL
  }

  public ApplicantField {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(label, "label");
    Objects.requireNonNull(type, "type");
    options = List.copyOf(options);
    if ((type == Type.CHOICE) == options.isEmpty()) {
      throw new IllegalArgumentException(
          "applicant field " + id + ": a choice needs options, and only a choice has them");
    }
  }
}
