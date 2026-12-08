package org.enrollcheck.core.approval;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.store.OrgId;

/**
 * Stored approval requests (DR-11). Calls block; actors make them on the blocking dispatcher. A store failure throws
 * (after the store's own retries), typically {@link org.enrollcheck.core.store.StoreUnavailableException}.
 *
 * <p>Every change of a row goes through {@link #transition}, which writes the row and its audit event as ONE atomic
 * operation: both or neither. In PostgreSQL that is one transaction on the same pool as the audit log, so a decision
 * row is never APPROVED without its APPROVAL_DECIDED event, and there is no rollback write (NFR-01).
 */
public interface ApprovalStore {

  /** The audit event written together with a row change, as the next event of the row's session. */
  record AuditEntry(String actor, EventType type, Map<String, Object> payload, Instant at) {
    public AuditEntry {
      Objects.requireNonNull(actor, "actor");
      Objects.requireNonNull(type, "type");
      payload = Map.copyOf(payload);
      Objects.requireNonNull(at, "at");
    }
  }

  /**
   * Inserts a session's requests, all or none. A row whose actionId is already stored for the same organization and
   * session is left as it is (a retried insert); one stored for another session or organization fails the call.
   */
  void insert(List<PendingApproval> rows);

  /** One organization's request; empty for another organization's (TI-05). */
  Optional<PendingApproval> find(OrgId orgId, String actionId);

  /** One packet's requests in this organization, oldest first. */
  List<PendingApproval> forPacket(OrgId orgId, String packetId);

  /** The organization's requests, oldest first (the Approvals screen and the outbox, TI-05). */
  List<PendingApproval> forOrganization(OrgId orgId);

  /**
   * The requests of every organization that are still OPEN, ESCALATED or APPROVED: what the ApprovalActor reloads
   * after a restart. The one cross-organization read; only the ApprovalActor uses it.
   * PostgreSQL skips organizations that are being deleted (DR-16).
   */
  List<PendingApproval> unfinished();

  /**
   * Atomically: when the stored row still has {@code expected.version()}, replaces it with {@code next} (stored with
   * version {@code expected.version() + 1}) and appends {@code event} (if not null) to the row's session
   * audit log. Answers the stored row, or empty when the row changed meanwhile or is gone (nothing written). A
   * thrown exception means nothing was written (the transaction rolled back), except {@link OutcomeUnknownException}.
   */
  Optional<PendingApproval> transition(PendingApproval expected, PendingApproval next, AuditEntry event);

  /**
   * The store lost its connection while committing, so the transition may or may not have been written. Callers
   * must not say "nothing changed"; they re-read the row to learn which.
   */
  final class OutcomeUnknownException extends RuntimeException {
    public OutcomeUnknownException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}
