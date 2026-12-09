package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.core.model.ReviewReport;

/** Finished reviews (FR-22, FR-25) and the marks people add to them afterwards (UI-07, FR-28), per organization. */
public interface ReviewStore {

  /** A person's later mark on a finding: {@code kind} is DISMISSED or REVIEWED. */
  record Mark(String kind, String findingId, String user, Instant at, String reason) {}

  /** Saves the report of one review run (its session id is the run's id) of one of the organization's packets. */
  void saveReport(OrgId orgId, UUID packetId, ReviewReport report);

  /** The packet's latest report. */
  Optional<ReviewReport> report(OrgId orgId, UUID packetId);

  /** Adds a person's mark; a finding has at most one mark of each kind, and a second throws IllegalStateException. */
  void addMark(OrgId orgId, UUID packetId, Mark mark);

  /**
   * Adds several marks all or none: if any of them is already there (or repeated in the list), none is added and it
   * throws IllegalStateException.
   */
  void addMarks(OrgId orgId, UUID packetId, List<Mark> marks);

  List<Mark> marks(OrgId orgId, UUID packetId);
}
