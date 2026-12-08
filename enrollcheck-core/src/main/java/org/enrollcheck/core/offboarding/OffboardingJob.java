package org.enrollcheck.core.offboarding;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.UsageStore;

/**
 * DR-16: one organization's deletion job and, once DONE, its record. It holds no personal data and no organization
 * data: the organization's id, the platform admin's account id, times, the step, a fixed error sentence, how many rows,
 * nodes and files were removed per place, and the organization's monthly usage counts (DR-15).
 *
 * @param token the current claim's token; null while nobody holds the job
 * @param counts removed per place: table names, {@code graph_nodes}, {@code files}
 */
public record OffboardingJob(UUID jobId, OrgId orgId, UUID requestedBy, Instant requestedAt, State state, Step step,
    int attempts, UUID token, Instant updatedAt, Instant finishedAt, String lastError, Map<String, Long> counts,
    List<UsageStore.MonthUsage> usage) {

  /** QUEUED: waiting to be claimed; RUNNING: claimed; FAILED: gave up, the organization stays locked; DONE: deleted. */
  public enum State { QUEUED, RUNNING, FAILED, DONE }

  /**
   * In order. Every step can run again (after a restart or a retry) without harm. SETTLE waits out the longest
   * in-flight write (the job is parked until then), then deletes late nodes and files once more and checks again.
   */
  public enum Step {
    DRAIN, GRAPH, FILES, DATABASE, VERIFY, SETTLE, DONE;

    public Step next() {
      return this == DONE ? DONE : values()[ordinal() + 1];
    }
  }

  public OffboardingJob {
    Objects.requireNonNull(jobId, "jobId");
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(step, "step");
    counts = Map.copyOf(counts == null ? Map.of() : counts);
    usage = List.copyOf(usage == null ? List.of() : usage);
  }
}
