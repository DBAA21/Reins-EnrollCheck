package org.enrollcheck.core.offboarding;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.store.InMemoryModelConnectionStore;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.InMemoryPolicyData;
import org.enrollcheck.core.store.InMemoryRequirementData;
import org.enrollcheck.core.store.InMemorySignInAttemptStore;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.UsageStore;

/**
 * {@link OffboardingStore} over the in-memory stores (the test profile and the CLI): the same steps, guard and
 * fencing as PostgreSQL, with one monitor standing in for the transaction. Sign-in sessions live in the web tier's
 * own session store there; they end because the users are gone.
 */
public final class InMemoryOffboardingStore implements OffboardingStore {

  private final InMemoryOrganizationStore orgs;
  private final InMemoryUserStore users;
  private final InMemoryPacketData packets;
  private final InMemoryPolicyData policies;
  private final InMemoryRequirementData requirements;
  private final InMemoryApprovalStore approvals;
  private final InMemoryModelConnectionStore models;
  private final InMemorySignInAttemptStore attempts;
  private final Map<UUID, OffboardingJob> jobs = new LinkedHashMap<>();
  private final Map<UUID, Instant> claimedAt = new LinkedHashMap<>();
  private final Map<UUID, Instant> notBefore = new LinkedHashMap<>();

  public InMemoryOffboardingStore(InMemoryOrganizationStore orgs, InMemoryUserStore users, InMemoryPacketData packets,
      InMemoryPolicyData policies, InMemoryRequirementData requirements, InMemoryApprovalStore approvals,
      InMemoryModelConnectionStore models, InMemorySignInAttemptStore attempts) {
    this.orgs = orgs;
    this.users = users;
    this.packets = packets;
    this.policies = policies;
    this.requirements = requirements;
    this.approvals = approvals;
    this.models = models;
    this.attempts = attempts;
  }

  @Override
  public synchronized OffboardingJob request(OrgId orgId, UUID requestedBy, Instant now) {
    boolean admin = requestedBy != null && users.findById(requestedBy)
        .filter(u -> u.active() && u.role() == org.enrollcheck.core.store.Role.PLATFORM_ADMIN).isPresent();
    if (!admin) {
      throw new NotAllowedException();
    }
    if (!orgs.markDeleting(orgId)) {
      throw new NotActiveException();
    }
    var job = new OffboardingJob(UUID.randomUUID(), orgId, requestedBy, now, OffboardingJob.State.QUEUED,
        OffboardingJob.Step.DRAIN, 0, null, now, null, null, Map.of(), List.of());
    jobs.put(job.jobId(), job);
    return job;
  }

  @Override
  public synchronized Optional<OffboardingJob> job(UUID jobId) {
    return Optional.ofNullable(jobs.get(jobId));
  }

  @Override
  public synchronized List<OffboardingJob> jobs() {
    return jobs.values().stream().sorted(Comparator.comparing(OffboardingJob::requestedAt).reversed()).toList();
  }

  @Override
  public synchronized boolean retry(UUID jobId, Instant now) {
    OffboardingJob j = jobs.get(jobId);
    if (j == null || j.state() != OffboardingJob.State.FAILED) {
      return false;
    }
    notBefore.remove(jobId);
    // Rows VERIFY found are deleted again by DATABASE, which may run any number of times.
    OffboardingJob.Step step = j.step() == OffboardingJob.Step.VERIFY || j.step() == OffboardingJob.Step.SETTLE
        ? OffboardingJob.Step.DATABASE : j.step();
    put(j, OffboardingJob.State.QUEUED, step, 0, null, now, null, j.lastError(), j.counts(), j.usage());
    return true;
  }

  @Override
  public synchronized Optional<OffboardingJob> claim(Instant now, Duration staleAfter) {
    Optional<OffboardingJob> next = jobs.values().stream()
        .filter(j -> j.state() == OffboardingJob.State.QUEUED
            && !notBefore.getOrDefault(j.jobId(), Instant.MIN).isAfter(now)
            || j.state() == OffboardingJob.State.RUNNING
            && claimedAt.getOrDefault(j.jobId(), Instant.MIN).isBefore(now.minus(staleAfter)))
        .min(Comparator.comparing(OffboardingJob::requestedAt));
    return next.map(j -> {
      claimedAt.put(j.jobId(), now);
      notBefore.remove(j.jobId());
      return put(j, OffboardingJob.State.RUNNING, j.step(), j.attempts(), UUID.randomUUID(), now, null,
          j.lastError(), j.counts(), j.usage());
    });
  }

  private OffboardingJob holding(UUID jobId, UUID token) {
    OffboardingJob j = jobs.get(jobId);
    return j != null && j.state() == OffboardingJob.State.RUNNING && token.equals(j.token()) ? j : null;
  }

  @Override
  public synchronized boolean advance(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts,
      Instant now) {
    OffboardingJob j = holding(jobId, token);
    if (j == null) {
      return false;
    }
    Map<String, Long> all = new LinkedHashMap<>(j.counts());
    all.putAll(counts);
    boolean done = next == OffboardingJob.Step.DONE;
    claimedAt.put(jobId, now);
    put(j, done ? OffboardingJob.State.DONE : OffboardingJob.State.RUNNING, next, 0, done ? null : token, now,
        done ? now : null, done ? null : j.lastError(), all, j.usage());
    return true;
  }

  @Override
  public synchronized boolean park(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts,
      Instant notBefore, Instant now) {
    OffboardingJob j = holding(jobId, token);
    if (j == null) {
      return false;
    }
    this.notBefore.put(jobId, notBefore);
    Map<String, Long> all = new LinkedHashMap<>(j.counts());
    all.putAll(counts);
    put(j, OffboardingJob.State.QUEUED, next, 0, null, now, null, j.lastError(), all, j.usage());
    return true;
  }

  @Override
  public synchronized boolean requeue(UUID jobId, UUID token, String error, Instant notBefore, Instant now) {
    OffboardingJob j = holding(jobId, token);
    if (j == null) {
      return false;
    }
    this.notBefore.put(jobId, notBefore);
    put(j, OffboardingJob.State.QUEUED, j.step(), j.attempts() + 1, null, now, null, error, j.counts(), j.usage());
    return true;
  }

  @Override
  public synchronized boolean fail(UUID jobId, UUID token, String error, Instant now) {
    OffboardingJob j = holding(jobId, token);
    if (j == null) {
      return false;
    }
    put(j, OffboardingJob.State.FAILED, j.step(), j.attempts() + 1, null, now, null, error, j.counts(), j.usage());
    return true;
  }

  private OffboardingJob put(OffboardingJob j, OffboardingJob.State state, OffboardingJob.Step step, int attempts,
      UUID token, Instant now, Instant finishedAt, String error, Map<String, Long> counts,
      List<UsageStore.MonthUsage> usage) {
    var next = new OffboardingJob(j.jobId(), j.orgId(), j.requestedBy(), j.requestedAt(), state, step, attempts, token,
        now, finishedAt, error, counts, usage);
    jobs.put(j.jobId(), next);
    return next;
  }

  @Override
  public List<String> accountEmails(OrgId orgId) {
    return users.list(orgId).stream().map(u -> u.email()).toList();
  }

  @Override
  public Map<String, Long> deleteOrganizationData(OrgId orgId, UUID jobId, UUID token, List<String> accountKeys) {
    // The users' lock is taken first, as InMemoryOrganizationStore.createWithFirstAdmin does.
    synchronized (users) {
      synchronized (orgs) {
        synchronized (this) {
          OffboardingJob job = holding(jobId, token);
          if (job == null || !job.orgId().equals(orgId) || job.step() != OffboardingJob.Step.DATABASE) {
            throw new IllegalStateException("no deletion job holds the organization at its database step");
          }
          boolean found = orgs.find(orgId).isPresent();
          if (found && !orgs.deleting(orgId)) {
            throw new IllegalStateException("the organization is not being deleted");
          }
          List<UsageStore.MonthUsage> usage = !found ? job.usage() : packets.monthly(orgId,
              java.time.YearMonth.of(2000, 1), java.time.YearMonth.now(java.time.ZoneOffset.UTC).plusYears(1),
              java.time.ZoneOffset.UTC).stream().filter(m -> m.reviews() > 0 || m.llmCalls() > 0).toList();
          Map<String, Long> counts = new LinkedHashMap<>();
          counts.put("sign_in_attempts", attempts.removeAccounts(accountKeys));
          counts.put("requirement_overrides", requirements.removeOrganization(orgId));
          counts.putAll(policies.removeOrganization(orgId));
          counts.put("approval_requests", approvals.removeOrganization(orgId));
          counts.putAll(packets.removeOrganization(orgId));
          counts.put("model_connections", models.removeOrganization(orgId));
          counts.put("users", users.removeOrganization(orgId));
          counts.putAll(orgs.remove(orgId));
          // Added to earlier runs' counts, in the same step as the deletes.
          Map<String, Long> all = new LinkedHashMap<>(job.counts());
          counts.forEach((k, v) -> all.merge(k, v, Long::sum));
          put(job, job.state(), job.step(), job.attempts(), job.token(), job.updatedAt(), job.finishedAt(),
              job.lastError(), all, usage);
          return counts;
        }
      }
    }
  }

  @Override
  public long liveIndexingClaims(OrgId orgId, Instant since) {
    return policies.liveClaims(orgId, since);
  }

  @Override
  public Map<String, Long> leftovers(OrgId orgId) {
    Map<String, Long> out = new LinkedHashMap<>(packets.rowsOf(orgId));
    count(out, "organizations", orgs.find(orgId).isPresent() ? 1 : 0);
    count(out, "users", users.list(orgId).size());
    count(out, "organization_plugins", orgs.find(orgId).isPresent() ? orgs.enabledPlugins(orgId).size() : 0);
    count(out, "policy_documents", policies.rowsOf(orgId));
    count(out, "requirement_overrides", requirements.rowsOf(orgId));
    count(out, "approval_requests", approvals.rowsOf(orgId));
    count(out, "model_connections", models.rowsOf(orgId));
    return out;
  }

  private static void count(Map<String, Long> out, String table, long n) {
    if (n > 0) {
      out.put(table, n);
    }
  }
}
