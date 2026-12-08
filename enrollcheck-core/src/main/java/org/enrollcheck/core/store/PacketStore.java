package org.enrollcheck.core.store;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Packets (FR-25, TI-01): every read and write is scoped to one organization, except the restart sweep. */
public interface PacketStore {

  /**
   * Inserts or replaces the packet, within its own organization. An id that belongs to another organization's packet
   * throws {@link IllegalStateException}; it is never overwritten.
   */
  void save(PacketRow row);

  Optional<PacketRow> find(OrgId orgId, UUID packetId);

  /** The organization's packets, newest first. */
  List<PacketRow> packets(OrgId orgId);

  /** FR-25: at start, packets in any of these statuses in every organization, to mark a cut-off review Failed.
   * PostgreSQL skips organizations that are being deleted (DR-16). */
  List<PacketRow> withStatus(List<String> statuses);
}
