package org.enrollcheck.core.offboarding;

import java.time.Duration;

/**
 * DR-16: the deletion job's limits.
 *
 * @param drainTimeout how long DRAIN waits for reviews and approval timers to stop before it goes on
 * @param pollInterval how often an idle job actor looks for work
 * @param staleClaimAfter a RUNNING job not renewed for this long is claimed again (its actor died)
 * @param retryDelay the first wait after a transient failure, doubled each time
 * @param maxAttempts transient failures of one step before the job ends FAILED
 * @param graphBatch nodes deleted per graph call
 * @param stepTimeout a step still running after this long counts as a failure (its late result is ignored)
 */
public record OffboardingSettings(Duration drainTimeout, Duration pollInterval, Duration staleClaimAfter,
    Duration retryDelay, int maxAttempts, int graphBatch, Duration stepTimeout) {

  /** A stale claim must outlast a step, or a slow step's job would be claimed twice. */
  public OffboardingSettings {
    if (staleClaimAfter.compareTo(stepTimeout) <= 0) {
      throw new IllegalArgumentException("staleClaimAfter must be longer than stepTimeout");
    }
  }

  public static final OffboardingSettings DEFAULTS = new OffboardingSettings(Duration.ofSeconds(30),
      Duration.ofSeconds(30), Duration.ofMinutes(15), Duration.ofSeconds(5), 5, 1000, Duration.ofMinutes(10));
}
