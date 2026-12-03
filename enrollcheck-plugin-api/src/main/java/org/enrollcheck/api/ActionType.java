package org.enrollcheck.api;

import java.util.Objects;

/**
 * An outbound action the plugin allows, with its recipient role and draft template. In the
 * template, {@code {{findings}}} is replaced by a list of the VERIFIED findings and
 * {@code {{packetId}}} by the packet id.
 *
 * <p>Api 1.4, both optional (null): {@code subjectTemplate} is the email's subject line, where {@code {{packetId}}}
 * and {@code {{<applicant field id>}}} are replaced; {@code recipientNameField} is the applicant field holding the
 * recipient's name.
 */
public record ActionType(String id, String recipientRole, String draftTemplate, String subjectTemplate,
    String recipientNameField) {
  public ActionType {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(recipientRole, "recipientRole");
    Objects.requireNonNull(draftTemplate, "draftTemplate");
  }

  /** Without a subject or recipient name (api 1.3 shape). */
  public ActionType(String id, String recipientRole, String draftTemplate) {
    this(id, recipientRole, draftTemplate, null, null);
  }
}
