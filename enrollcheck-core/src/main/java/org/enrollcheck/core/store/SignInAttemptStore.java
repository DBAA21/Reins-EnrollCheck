package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.UUID;

/**
 * DR-14: sign-in attempts, by pseudonymous account key and IP key (HMACs, never the email or the address). Not
 * organization data: an attempt for an unknown email belongs to no organization (a listed exception to TI-01, like
 * the session tables). Rows older than the retention are removed on insert.
 *
 * <p>An attempt is recorded PENDING before anything is counted, so a burst of parallel attempts sees itself: each
 * counts the others' pending rows as failures (owner decision: record before counting).
 */
public interface SignInAttemptStore {

  enum Outcome {
    PENDING,
    FAILED,
    SUCCEEDED,
    /** Refused without checking the password: the account or the address was locked. */
    LOCKED,
    /** A failure the account's later success reset; it no longer counts for the account (it still does for the IP). */
    CLEARED
  }

  /**
   * What counts against an attempt. {@code accountFailures}: FAILED or PENDING attempts on the account since {@code
   * since} (a success clears the account's failures); {@code ipFailures}: FAILED, CLEARED or PENDING attempts from the
   * address since {@code since}. The newest of each is when its lock would start (null when there are none).
   */
  record Counts(int accountFailures, Instant accountNewest, int ipFailures, Instant ipNewest) {}

  /** Records a PENDING attempt at {@code at}, after removing attempts from before {@code purgeBefore}. */
  UUID start(String accountKey, String ipKey, Instant at, Instant purgeBefore);

  /** The failures that count against attempt {@code self} (which itself is not counted). */
  Counts counts(String accountKey, String ipKey, Instant since, UUID self);

  /** Sets the outcome; SUCCEEDED also marks the account's FAILED attempts CLEARED (a success resets the account). */
  void finish(UUID attempt, Outcome outcome);
}
