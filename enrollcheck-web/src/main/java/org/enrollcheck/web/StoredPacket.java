package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;

/**
 * What the web app keeps per packet (in the packet store, as JSON beside its indexed columns). It belongs to one
 * organization ({@code orgId}, TI-01); its files are in the FileStore under that organization ({@code
 * StoredDocument.fileKey}, DS-07). {@code trajectoryPath} names the session's audit log ({@code audit:<sessionId>}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StoredPacket(
    String packetId,
    String pluginId,
    Map<String, String> applicant,
    LocalDate asOfDate,
    List<StoredDocument> documents,
    Instant createdAt,
    PacketStatus status,
    String sessionId,
    String trajectoryPath,
    String error,
    Instant reviewStartedAt,
    Map<String, List<String>> ruleOutcomes,
    String rerunOf,
    String orgId,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<OrgRequirement> requirementChanges) {

  public StoredPacket {
    applicant = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(applicant));
    documents = List.copyOf(documents);
    ruleOutcomes = ruleOutcomes == null ? Map.of() : Map.copyOf(ruleOutcomes);
    // KL-04, KL-05: packets stored before organization requirements have none.
    requirementChanges = requirementChanges == null ? List.of() : List.copyOf(requirementChanges);
  }

  /** Without organization requirement changes. */
  public StoredPacket(String packetId, String pluginId, Map<String, String> applicant, LocalDate asOfDate,
      List<StoredDocument> documents, Instant createdAt, PacketStatus status, String sessionId, String trajectoryPath,
      String error, Instant reviewStartedAt, Map<String, List<String>> ruleOutcomes, String rerunOf, String orgId) {
    this(packetId, pluginId, applicant, asOfDate, documents, createdAt, status, sessionId, trajectoryPath, error,
        reviewStartedAt, ruleOutcomes, rerunOf, orgId, List.of());
  }

  /**
   * The organization requirement changes this packet's review ran with (KL-04, KL-05), as one snapshot: the packet
   * view rebuilds the same requirements from it after a change is undone.
   */
  public OrgRequirements orgRequirements() {
    return requirementChanges.isEmpty() ? OrgRequirements.NONE
        : OrgRequirements.of(OrgId.of(orgId), pluginId, requirementChanges);
  }

  /** The packet with the requirement snapshot its review runs with. */
  public StoredPacket withRequirements(OrgRequirements snapshot) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, status, sessionId,
        trajectoryPath, error, reviewStartedAt, ruleOutcomes, rerunOf, orgId, snapshot.changes());
  }

  /** One uploaded document: the name staff gave it, how many pages were read from it, and its FileStore key. */
  public record StoredDocument(String documentId, String typeId, String fileName, int pages, String fileKey) {}

  public StoredPacket reviewing(Instant startedAt) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, PacketStatus.REVIEWING, null,
        null, null, startedAt, Map.of(), rerunOf, orgId, requirementChanges);
  }

  /** Waiting for approval: the session and its rule outcomes are known before its report (see PacketService). */
  public StoredPacket waitingForApproval(String newSessionId, String newTrajectoryPath, Map<String, List<String>> outcomes) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, PacketStatus.NEEDS_APPROVAL,
        newSessionId, newTrajectoryPath, error, reviewStartedAt, outcomes, rerunOf, orgId, requirementChanges);
  }

  /** FR-26: this packet is a new run of {@code original} (same files and form, its own report and audit log). */
  public StoredPacket asRerunOf(String original) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, status, sessionId,
        trajectoryPath, error, reviewStartedAt, ruleOutcomes, original, orgId, requirementChanges);
  }

  public StoredPacket withStatus(PacketStatus newStatus) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, newStatus, sessionId,
        trajectoryPath, error, reviewStartedAt, ruleOutcomes, rerunOf, orgId, requirementChanges);
  }

  /**
   * @param outcomes each requirement's rule outcomes (PASS, FAIL, INDETERMINATE, ...) from the audit log's
   *     RULE_RESULT events, so the app never shows a requirement as complete when a check could not decide
   */
  public StoredPacket finished(PacketStatus newStatus, String newSessionId, String newTrajectoryPath, String newError,
      Map<String, List<String>> outcomes) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, newStatus, newSessionId,
        newTrajectoryPath, newError, reviewStartedAt, outcomes, rerunOf, orgId, requirementChanges);
  }
}
