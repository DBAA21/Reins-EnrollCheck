package org.enrollcheck.core.store;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.api.Passage;

/**
 * The indexer's job queue over every organization's policy documents (DR-12). Only the PolicyIndexer uses it; web
 * controllers get the org-scoped {@link PolicyStore} instead (review finding 11).
 *
 * <p>Fencing (review finding 1): {@link #claim} gives each job a fresh claim token. Every record call names that
 * token and applies only while the row still holds it in the claimed status; otherwise it changes nothing and
 * answers false, so a late or stale result is discarded. REMOVING always wins.
 */
public interface PolicyJobs {

  /** What a claim is for. */
  enum Kind { INDEX, REMOVE }

  /** A claimed job: the document as claimed (attempts already counted) and its token. */
  record Job(Kind kind, PolicyDocument document, UUID token) {}

  /**
   * Claims the next job, if any, so that two indexers never claim the same one: a QUEUED document whose
   * {@code notBefore} has passed (becomes INDEXING, attempts + 1); an INDEXING document whose claim is older than
   * {@code staleAfter} (its indexer died; claimed again, attempts + 1); or a REMOVING document not claimed in the last
   * {@code staleAfter} and whose {@code notBefore} has passed.
   */
  Optional<Job> claim(Instant now, Duration staleAfter);

  /**
   * In one transaction: READY with the passages, only if the row is still INDEXING under {@code token}. False:
   * nothing changed (stale token, or the document is being removed).
   */
  boolean recordReady(UUID documentId, UUID token, List<Passage> passages, Instant now);

  /** FAILED with a plain sentence, only if still INDEXING under {@code token}. */
  boolean recordFailed(UUID documentId, UUID token, String error, Instant now);

  /**
   * A transient failure: an INDEXING job goes back to QUEUED, a REMOVING one stays REMOVING; both unclaimed until
   * {@code notBefore}. Only under {@code token}.
   */
  boolean requeue(UUID documentId, UUID token, String error, Instant notBefore);

  /** In one transaction: passages deleted and the row a REMOVED tombstone, only if still REMOVING under the token. */
  boolean recordRemoved(UUID documentId, UUID token, Instant now);
}
