package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One stored packet: the columns the stores filter and sort on, and the web app's own record of the packet as JSON
 * ({@code data}). {@code status} is the web app's packet status (Uploaded, Reviewing, Needs approval, Done, Failed).
 */
public record PacketRow(OrgId orgId, UUID packetId, String pluginId, String status, Instant createdAt, String data) {
  public PacketRow {
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(packetId, "packetId");
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(data, "data");
  }
}
