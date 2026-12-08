package org.enrollcheck.core.store;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.PolicyDocument.Status;

/**
 * Policy documents, passages and the indexing queue in memory, with the same org scoping and fencing as the
 * PostgreSQL stores. For unit tests and runs without a database. Every method is synchronized, which stands in for
 * the row locks of {@code FOR UPDATE SKIP LOCKED}; {@link InMemoryRequirementData} shares this monitor, which stands in
 * for the locks that make saving a requirement change and removing its policy document exclusive.
 */
public final class InMemoryPolicyData implements PolicyStore, PolicyJobs {

  private final Map<UUID, PolicyDocument> documents = new LinkedHashMap<>();
  private final Map<UUID, List<Passage>> passages = new LinkedHashMap<>();
  /** The requirement changes citing documents (KL-04); set by an {@link InMemoryRequirementData} on this monitor. */
  private InMemoryRequirementData requirements;

  synchronized void citedBy(InMemoryRequirementData store) {
    this.requirements = store;
  }

  /** Whether {@code chunkId} is a passage of the organization's READY document {@code documentId} of the plugin. */
  synchronized boolean readyPassage(OrgId orgId, String pluginId, UUID documentId, String chunkId) {
    PolicyDocument d = find(orgId, documentId).orElse(null);
    return d != null && d.pluginId().equals(pluginId) && d.status() == Status.READY
        && passages.getOrDefault(documentId, List.of()).stream().anyMatch(p -> p.chunkId().equals(chunkId));
  }

  @Override
  public synchronized void add(PolicyDocument document) {
    if (documents.containsKey(document.id())) {
      throw new IllegalStateException("document " + document.id() + " exists");
    }
    documents.put(document.id(), document);
  }

  @Override
  public synchronized List<PolicyDocument> list(OrgId orgId) {
    return documents.values().stream()
        .filter(d -> d.orgId().equals(orgId) && d.status().listed())
        .sorted(Comparator.comparing(PolicyDocument::uploadedAt).reversed().thenComparing(PolicyDocument::id))
        .toList();
  }

  @Override
  public synchronized Optional<PolicyDocument> find(OrgId orgId, UUID documentId) {
    return Optional.ofNullable(documents.get(documentId)).filter(d -> d.orgId().equals(orgId));
  }

  @Override
  public synchronized boolean requestRemoval(OrgId orgId, UUID documentId) {
    return requestRemoval(orgId, documentId, o -> false) instanceof Removal.Removed;
  }

  @Override
  public synchronized Removal requestRemoval(OrgId orgId, UUID documentId,
      java.util.function.Predicate<RequirementOverride> superseded) {
    PolicyDocument d = find(orgId, documentId).orElse(null);
    if (d == null || !d.status().listed()) {
      return new Removal.NotFound();
    }
    List<RequirementOverride> citing = requirements == null ? List.of() : requirements.activeCiting(orgId, documentId);
    List<RequirementOverride> blocking = citing.stream().filter(o -> !superseded.test(o)).toList();
    if (!blocking.isEmpty()) {
      return new Removal.Cited(blocking);
    }
    List<RequirementOverride> retired = citing.isEmpty() ? List.of() : requirements.retire(citing);
    markRemoving(orgId, documentId);
    return new Removal.Removed(retired);
  }

  private void markRemoving(OrgId orgId, UUID documentId) {
    PolicyDocument d = find(orgId, documentId).orElseThrow();
    // REMOVING wins: the token is cleared, so a running attempt can't record anything.
    documents.put(documentId, d.with(Status.REMOVING, d.attempts(), null, null, null, null, d.passageCount(), null));
  }

  @Override
  public synchronized List<PolicyPassage> readyPassages(OrgId orgId, String pluginId) {
    List<PolicyPassage> out = new ArrayList<>();
    documents.values().stream()
        .filter(d -> d.orgId().equals(orgId) && d.pluginId().equals(pluginId) && d.status() == Status.READY)
        .sorted(Comparator.comparing(PolicyDocument::uploadedAt).thenComparing(PolicyDocument::id))
        .forEach(d -> passages.getOrDefault(d.id(), List.of())
            .forEach(p -> out.add(new PolicyPassage(d.id(), d.pluginId(), d.fileName(), p))));
    return out;
  }

  @Override
  public synchronized Optional<Job> claim(Instant now, Duration staleAfter) {
    Instant stale = now.minus(staleAfter);
    Optional<PolicyDocument> next = documents.values().stream()
        .filter(d -> switch (d.status()) {
          case QUEUED -> d.notBefore() == null || !d.notBefore().isAfter(now);
          case INDEXING -> d.claimedAt() != null && d.claimedAt().isBefore(stale);
          case REMOVING -> (d.claimedAt() == null || d.claimedAt().isBefore(stale))
              && (d.notBefore() == null || !d.notBefore().isAfter(now));
          default -> false;
        })
        .min(Comparator.comparing(PolicyDocument::uploadedAt).thenComparing(PolicyDocument::id));
    if (next.isEmpty()) {
      return Optional.empty();
    }
    PolicyDocument d = next.get();
    UUID token = UUID.randomUUID();
    boolean remove = d.status() == Status.REMOVING;
    PolicyDocument claimed = remove
        ? d.with(Status.REMOVING, d.attempts(), token, now, d.notBefore(), null, d.passageCount(), d.error())
        : d.with(Status.INDEXING, d.attempts() + 1, token, now, null, null, null, d.error());
    documents.put(d.id(), claimed);
    return Optional.of(new Job(remove ? Kind.REMOVE : Kind.INDEX, claimed, token));
  }

  private PolicyDocument holding(UUID documentId, UUID token, Status status) {
    PolicyDocument d = documents.get(documentId);
    return d != null && d.status() == status && token.equals(d.claimToken()) ? d : null;
  }

  @Override
  public synchronized boolean recordReady(UUID documentId, UUID token, List<Passage> ready, Instant now) {
    PolicyDocument d = holding(documentId, token, Status.INDEXING);
    if (d == null) {
      return false;
    }
    passages.put(documentId, List.copyOf(ready));
    documents.put(documentId, d.with(Status.READY, d.attempts(), null, d.claimedAt(), null, now, ready.size(), null));
    return true;
  }

  @Override
  public synchronized boolean recordFailed(UUID documentId, UUID token, String error, Instant now) {
    PolicyDocument d = holding(documentId, token, Status.INDEXING);
    if (d == null) {
      return false;
    }
    documents.put(documentId, d.with(Status.FAILED, d.attempts(), null, d.claimedAt(), null, now, null, error));
    return true;
  }

  @Override
  public synchronized boolean requeue(UUID documentId, UUID token, String error, Instant notBefore) {
    PolicyDocument d = documents.get(documentId);
    if (d == null || !token.equals(d.claimToken())
        || (d.status() != Status.INDEXING && d.status() != Status.REMOVING)) {
      return false;
    }
    Status s = d.status() == Status.INDEXING ? Status.QUEUED : Status.REMOVING;
    documents.put(documentId, d.with(s, d.attempts(), null, null, notBefore, null, d.passageCount(), error));
    return true;
  }

  @Override
  public synchronized boolean recordRemoved(UUID documentId, UUID token, Instant now) {
    PolicyDocument d = holding(documentId, token, Status.REMOVING);
    if (d == null) {
      return false;
    }
    passages.remove(documentId);
    documents.put(documentId, d.with(Status.REMOVED, d.attempts(), null, d.claimedAt(), null, now, 0, null));
    return true;
  }

  /** DR-16: removes the organization's documents, tombstones included, and their passages; answers how many. */
  public synchronized java.util.Map<String, Long> removeOrganization(OrgId orgId) {
    var mine = documents.values().stream().filter(d -> d.orgId().equals(orgId)).map(PolicyDocument::id).toList();
    long passageCount = mine.stream().mapToLong(id -> passages.getOrDefault(id, List.of()).size()).sum();
    mine.forEach(id -> {
      documents.remove(id);
      passages.remove(id);
    });
    return java.util.Map.of("policy_documents", (long) mine.size(), "policy_passages", passageCount);
  }

  /** DR-16: how many documents (any status) the organization still has. */
  public synchronized long rowsOf(OrgId orgId) {
    return documents.values().stream().filter(d -> d.orgId().equals(orgId)).count();
  }

  /** DR-16: the organization's documents an indexer holds a claim on, taken at or after {@code since}. */
  public synchronized long liveClaims(OrgId orgId, Instant since) {
    return documents.values().stream().filter(d -> d.orgId().equals(orgId)
        && (d.status() == Status.INDEXING || d.status() == Status.REMOVING) && d.claimToken() != null
        && d.claimedAt() != null && !d.claimedAt().isBefore(since)).count();
  }
}
