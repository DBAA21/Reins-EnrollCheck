package org.enrollcheck.core.spi;

import java.util.Objects;

/**
 * An outbound action the plugin allows, with its recipient role and draft template. In the
 * template, {@code {{findings}}} is replaced by a list of the VERIFIED findings and
 * {@code {{packetId}}} by the packet id.
 */
public record ActionType(String id, String recipientRole, String draftTemplate) {
  public ActionType {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(recipientRole, "recipientRole");
    Objects.requireNonNull(draftTemplate, "draftTemplate");
  }
}
