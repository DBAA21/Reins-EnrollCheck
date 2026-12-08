package org.enrollcheck.core.knowledge;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.store.OrgId;

/**
 * DR-16: a knowledge store that refuses a review's one write, the packet's graph load, for an organization that is
 * being deleted, checked right before the write. Reads pass through unchanged.
 */
public final class ActiveOrganizationKnowledge implements KnowledgeStore {

  /** The packet was not written: its organization is being deleted. */
  public static final class OrganizationNotActiveException extends IllegalStateException {
    public OrganizationNotActiveException() {
      super("The organization is being deleted.");
    }
  }

  private final KnowledgeStore delegate;
  private final Predicate<OrgId> active;

  public ActiveOrganizationKnowledge(KnowledgeStore delegate, Predicate<OrgId> active) {
    this.delegate = delegate;
    this.active = active;
  }

  @Override
  public void loadPacket(OrgId orgId, Packet packet, Set<String> applicableRequirementIds) {
    if (!active.test(orgId)) {
      throw new OrganizationNotActiveException();
    }
    delegate.loadPacket(orgId, packet, applicableRequirementIds);
  }

  @Override
  public List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds) {
    return delegate.passagesFor(pluginId, requirementIds);
  }

  @Override
  public List<ScoredPassage> search(String pluginId, String text, int k) {
    return delegate.search(pluginId, text, k);
  }

  @Override
  public List<ScoredPassage> search(KnowledgeScope scope, String pluginId, String text, int k) {
    return delegate.search(scope, pluginId, text, k);
  }

  @Override
  public List<ScoredPassage> searchPolicies(KnowledgeScope scope, String pluginId, String text, int k) {
    return delegate.searchPolicies(scope, pluginId, text, k);
  }

  @Override
  public List<ScoredPassage> policiesFor(KnowledgeScope scope, String pluginId, Set<String> requirementIds, int k) {
    return delegate.policiesFor(scope, pluginId, requirementIds, k);
  }

  @Override
  public List<ScoredPassage> neighbors(String pluginId, String chunkId) {
    return delegate.neighbors(pluginId, chunkId);
  }

  @Override
  public List<GraphRow> query(NamedQuery query, Map<String, Object> params) {
    return delegate.query(query, params);
  }
}
