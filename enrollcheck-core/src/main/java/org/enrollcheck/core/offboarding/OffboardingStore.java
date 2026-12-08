package org.enrollcheck.core.offboarding;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.core.store.OrgId;

/**
 * DR-16: deleting one organization. The request side marks the organization DELETING and queues its job in one step;
 * the job side (only the OffboardingActor) claims the job and moves it through its steps under a claim token, like the
 * policy indexer's queue: every write names the token and applies only while the job still holds it, so a late or
 * stale result changes nothing. Implementations: in memory (tests, the CLI) and PostgreSQL. Calls block.
 */
public interface OffboardingStore {

  /** The request was refused; nothing changed. */
  final class NotActiveException extends RuntimeException {
    public NotActiveException() {
      super("The organization is not active.");
    }
  }

  /**
   * One step: the organization becomes DELETING and a QUEUED job (step DRAIN) is stored, or nothing changes.
   *
   * @throws NotActiveException when there is no such organization or it is already being deleted
   */
  OffboardingJob request(OrgId orgId, UUID requestedBy, Instant now);

  Optional<OffboardingJob> job(UUID jobId);

  /** Every job and record, newest first (platform admins only; no organization data). */
  List<OffboardingJob> jobs();

  /** A FAILED job goes back to QUEUED with its attempts reset; false when the job is not FAILED. */
  boolean retry(UUID jobId, Instant now);

  // ---- job side

  /**
   * Claims the next job with a fresh token: a QUEUED one whose retry time has passed, or a RUNNING one whose claim is
   * older than {@code staleAfter} (its actor died). The job keeps its step, so the work resumes there.
   */
  Optional<OffboardingJob> claim(Instant now, Duration staleAfter);

  /**
   * The step is done: the job moves to {@code next} (DONE ends it), attempts reset, {@code counts} added to its record,
   * the claim renewed. Only under {@code token} while RUNNING; false otherwise (nothing changed).
   */
  boolean advance(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts, Instant now);

  /** A transient failure: back to QUEUED until {@code notBefore}, attempts + 1. Only under {@code token}. */
  boolean requeue(UUID jobId, UUID token, String error, Instant notBefore, Instant now);

  /** Gave up: FAILED with a fixed sentence; the organization stays DELETING. Only under {@code token}. */
  boolean fail(UUID jobId, UUID token, String error, Instant now);

  /** The emails of the organization's users (to find their sign-in attempts and sessions); empty once deleted. */
  List<String> accountEmails(OrgId orgId);

  /**
   * Deletes every row of the organization in one transaction, with the sign-in attempts under {@code accountKeys}
   * and its users' sessions. Refuses (throws) unless the organization is DELETING; does nothing once it is gone.
   *
   * @return rows removed per table; empty when the organization was already gone
   */
  Map<String, Long> deleteOrganizationData(OrgId orgId, List<String> accountKeys);

  /** Rows that still carry the organization's id, per table (only tables with any); empty when none remain. */
  Map<String, Long> leftovers(OrgId orgId);
}
