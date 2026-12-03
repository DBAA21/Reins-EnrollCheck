package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the web app keeps per packet in {@code <dataDir>/packets/<packetId>/packet.json}. The uploaded files and
 * manifest.json are beside it in {@code upload/}; the report and the audit log stay where the session wrote them
 * ({@code trajectoryPath} is the audit log).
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
    String rerunOf) {

  public StoredPacket {
    applicant = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(applicant));
    documents = List.copyOf(documents);
    ruleOutcomes = ruleOutcomes == null ? Map.of() : Map.copyOf(ruleOutcomes);
  }

  /** One uploaded document: the name staff gave it and how many pages were read from it. */
  public record StoredDocument(String documentId, String typeId, String fileName, int pages) {}

  public StoredPacket reviewing(Instant startedAt) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, PacketStatus.REVIEWING, null,
        null, null, startedAt, Map.of(), rerunOf);
  }

  /** Waiting for approval: the session and its rule outcomes are known before its report (see PacketService). */
  public StoredPacket waitingForApproval(String newSessionId, String newTrajectoryPath, Map<String, List<String>> outcomes) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, PacketStatus.NEEDS_APPROVAL,
        newSessionId, newTrajectoryPath, error, reviewStartedAt, outcomes, rerunOf);
  }

  /** FR-26: this packet is a new run of {@code original} (same files and form, its own report and audit log). */
  public StoredPacket asRerunOf(String original) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, status, sessionId,
        trajectoryPath, error, reviewStartedAt, ruleOutcomes, original);
  }

  public StoredPacket withStatus(PacketStatus newStatus) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, newStatus, sessionId,
        trajectoryPath, error, reviewStartedAt, ruleOutcomes, rerunOf);
  }

  /**
   * @param outcomes each requirement's rule outcomes (PASS, FAIL, INDETERMINATE, ...) from the audit log's
   *     RULE_RESULT events, so the app never shows a requirement as complete when a check could not decide
   */
  public StoredPacket finished(PacketStatus newStatus, String newSessionId, String newTrajectoryPath, String newError,
      Map<String, List<String>> outcomes) {
    return new StoredPacket(packetId, pluginId, applicant, asOfDate, documents, createdAt, newStatus, newSessionId,
        newTrajectoryPath, newError, reviewStartedAt, outcomes, rerunOf);
  }
}
