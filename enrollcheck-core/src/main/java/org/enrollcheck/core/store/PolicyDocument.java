package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One organization policy document (KL-01, KL-02, DR-12) and its indexing state. The file lives in the FileStore under
 * {@code fileKey}; its passages, once READY, in the policy passage table. A removed document stays as a REMOVED
 * tombstone row without passages, chunks or file, so an old report citing it can say it was removed.
 *
 * <p>{@code claimToken} fences the indexer: only the holder of the current token may record a result, and only while
 * the row is still in the state it claimed. {@code attempts} counts claims of an indexing job.
 */
public record PolicyDocument(
    UUID id,
    OrgId orgId,
    String pluginId,
    String fileName,
    String fileKey,
    long sizeBytes,
    Instant uploadedAt,
    String uploadedBy,
    Status status,
    int attempts,
    UUID claimToken,
    Instant claimedAt,
    Instant notBefore,
    Instant finishedAt,
    Integer passageCount,
    String error) {

  /**
   * QUEUED → INDEXING → READY or FAILED (or back to QUEUED for a retry). Removal: any status → REMOVING (hidden at
   * once, KL-02) → REMOVED (tombstone).
   */
  public enum Status { QUEUED, INDEXING, READY, FAILED, REMOVING, REMOVED;

    /** Shown in the organization's document list; REMOVING and REMOVED are not (review finding 8). */
    public boolean listed() {
      return this != REMOVING && this != REMOVED;
    }
  }

  public PolicyDocument {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(fileName, "fileName");
    Objects.requireNonNull(fileKey, "fileKey");
    Objects.requireNonNull(uploadedAt, "uploadedAt");
    Objects.requireNonNull(status, "status");
  }

  /** A newly uploaded document, waiting to be indexed. */
  public static PolicyDocument queued(UUID id, OrgId orgId, String pluginId, String fileName, String fileKey,
      long sizeBytes, Instant uploadedAt, String uploadedBy) {
    return new PolicyDocument(id, orgId, pluginId, fileName, fileKey, sizeBytes, uploadedAt, uploadedBy, Status.QUEUED,
        0, null, null, null, null, null, null);
  }

  PolicyDocument with(Status s, int attempts, UUID token, Instant claimedAt, Instant notBefore, Instant finishedAt,
      Integer passageCount, String error) {
    return new PolicyDocument(id, orgId, pluginId, fileName, fileKey, sizeBytes, uploadedAt, uploadedBy, s, attempts,
        token, claimedAt, notBefore, finishedAt, passageCount, error);
  }
}
