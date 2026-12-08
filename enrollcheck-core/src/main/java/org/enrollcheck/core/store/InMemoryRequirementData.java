package org.enrollcheck.core.store;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.enrollcheck.core.knowledge.PassageScope;
import org.enrollcheck.core.requirements.OrgRequirements;

/**
 * Organization requirement changes in memory, with the same org scoping and rules as the PostgreSQL store. For unit
 * tests and runs without a database. Every method holds the monitor of the {@link InMemoryPolicyData} it is built on,
 * so saving a change and removing its policy document exclude each other, as the row locks do on PostgreSQL, and a
 * snapshot reads policies and changes consistently.
 */
public final class InMemoryRequirementData implements RequirementStore {

  private final InMemoryPolicyData policies;
  private final Clock clock;
  private final List<RequirementOverride> rows = new ArrayList<>();

  public InMemoryRequirementData(InMemoryPolicyData policies, Clock clock) {
    this.policies = policies;
    this.clock = clock;
    policies.citedBy(this);
  }

  public InMemoryRequirementData(InMemoryPolicyData policies) {
    this(policies, Clock.systemUTC());
  }

  @Override
  public List<RequirementOverride> active(OrgId orgId, String pluginId) {
    synchronized (policies) {
      return rows.stream().filter(o -> o.orgId().equals(orgId) && o.pluginId().equals(pluginId) && o.active())
          .sorted(Comparator.comparing(RequirementOverride::createdAt).thenComparing(RequirementOverride::id)).toList();
    }
  }

  @Override
  public Optional<RequirementOverride> find(OrgId orgId, UUID id) {
    synchronized (policies) {
      return rows.stream().filter(o -> o.id().equals(id) && o.orgId().equals(orgId)).findFirst();
    }
  }

  /** The policy document of a usable citation; empty when it isn't the organization's READY passage. */
  private Optional<UUID> usable(OrgId orgId, String pluginId, String chunkId) {
    if (!PassageScope.isPolicy(chunkId)) {
      return Optional.empty();
    }
    UUID doc;
    try {
      doc = UUID.fromString(PassageScope.documentIdOf(chunkId));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    return policies.readyPassage(orgId, pluginId, doc, chunkId) ? Optional.of(doc) : Optional.empty();
  }

  @Override
  public Saved add(NewAddition a) {
    synchronized (policies) {
      var doc = usable(a.orgId(), a.pluginId(), a.policyChunkId());
      if (doc.isEmpty()) {
        return new Saved.PassageUnusable();
      }
      var added = rows.stream().filter(o -> o.orgId().equals(a.orgId()) && o.pluginId().equals(a.pluginId())
          && o.kind() == RequirementOverride.Kind.ADD).toList();
      if (added.stream().filter(RequirementOverride::active).count() >= MAX_ADDED) {
        return new Saved.TooMany();
      }
      int next = added.stream().mapToInt(o -> OrgRequirements.number(o.requirementId())).max().orElse(0) + 1;
      var row = new RequirementOverride(UUID.randomUUID(), a.orgId(), a.pluginId(), RequirementOverride.Kind.ADD,
          OrgRequirements.orgId(next), null, null, null, null, null, null, null, a.description(), a.documentType(),
          doc.get(), a.policyChunkId(), clock.instant(), a.createdBy(), null, null);
      rows.add(row);
      return new Saved.Done(row);
    }
  }

  @Override
  public Saved tighten(NewTightening t, Predicate<RequirementOverride> superseded) {
    synchronized (policies) {
      var doc = usable(t.orgId(), t.pluginId(), t.policyChunkId());
      if (doc.isEmpty()) {
        return new Saved.PassageUnusable();
      }
      var same = rows.stream().filter(o -> o.orgId().equals(t.orgId()) && o.pluginId().equals(t.pluginId())
          && o.kind() == RequirementOverride.Kind.TIGHTEN && o.active() && o.requirementId().equals(t.requirementId())
          && o.checkKind().equals(t.checkKind()) && o.checkField().equals(t.checkField())).toList();
      if (same.stream().anyMatch(o -> !superseded.test(o))) {
        return new Saved.AlreadyTightened();
      }
      retire(same);
      var row = new RequirementOverride(UUID.randomUUID(), t.orgId(), t.pluginId(), RequirementOverride.Kind.TIGHTEN,
          t.requirementId(), t.checkKind(), t.checkField(), t.pluginUnit(), t.unit(), t.checkIndex(), t.value(),
          t.pluginValue(), null, null, doc.get(), t.policyChunkId(), clock.instant(), t.createdBy(), null, null);
      rows.add(row);
      return new Saved.Done(row);
    }
  }

  @Override
  public boolean remove(OrgId orgId, UUID id, String removedBy) {
    synchronized (policies) {
      for (int i = 0; i < rows.size(); i++) {
        var o = rows.get(i);
        if (o.id().equals(id) && o.orgId().equals(orgId) && o.active()) {
          rows.set(i, o.removed(clock.instant(), removedBy));
          return true;
        }
      }
      return false;
    }
  }

  @Override
  public ReviewSnapshot snapshot(OrgId orgId, String pluginId) {
    synchronized (policies) {
      return new ReviewSnapshot(policies.snapshot(orgId, pluginId),
          RequirementStore.changes(orgId, pluginId, active(orgId, pluginId)));
    }
  }

  /** The active changes citing one policy document. Called by the policy store under the shared monitor. */
  List<RequirementOverride> activeCiting(OrgId orgId, UUID documentId) {
    return rows.stream().filter(o -> o.orgId().equals(orgId) && o.policyDocumentId().equals(documentId)
        && o.active()).toList();
  }

  /** Retires changes that no longer apply. Called under the shared monitor. */
  List<RequirementOverride> retire(List<RequirementOverride> retired) {
    List<RequirementOverride> out = new ArrayList<>();
    for (var o : retired) {
      int i = rows.indexOf(o);
      var done = o.removed(clock.instant(), RequirementOverride.SUPERSEDED);
      rows.set(i, done);
      out.add(done);
    }
    return out;
  }

  /** DR-16: removes the organization's requirement changes, removed ones included; answers how many. */
  public long removeOrganization(OrgId orgId) {
    synchronized (policies) {
      int before = rows.size();
      rows.removeIf(r -> r.orgId().equals(orgId));
      return before - rows.size();
    }
  }

  /** DR-16: how many requirement changes the organization still has. */
  public long rowsOf(OrgId orgId) {
    synchronized (policies) {
      return rows.stream().filter(r -> r.orgId().equals(orgId)).count();
    }
  }
}
