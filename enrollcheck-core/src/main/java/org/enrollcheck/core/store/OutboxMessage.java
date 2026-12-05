package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One approved, simulated email in an organization's outbox (FR-18): saved, never sent. */
public record OutboxMessage(UUID id, OrgId orgId, String sessionId, String packetId, String actionId,
    String actionType, String recipientRole, String body, String approvedBy, Instant createdAt) {
  public OutboxMessage {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(actionId, "actionId");
    Objects.requireNonNull(body, "body");
    Objects.requireNonNull(createdAt, "createdAt");
  }

  /** How an executed action refers to its outbox entry. */
  public String reference() {
    return "outbox:" + id;
  }
}
