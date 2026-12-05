package org.enrollcheck.core.knowledge;

import java.util.Objects;
import java.util.Set;
import org.enrollcheck.core.store.OrgId;

/**
 * What one session may retrieve beyond the shared regulations (KL-03, TI-04): its organization, fixed by the
 * RetrieverActor from the session and never from the model, and the policy passage ids of its {@link OrgKnowledge}
 * snapshot. Stores filter on both before ranking, and the retriever drops any organization hit outside the set.
 */
public record KnowledgeScope(OrgId orgId, Set<String> allowedPolicyIds) {

  public KnowledgeScope {
    Objects.requireNonNull(orgId, "orgId");
    allowedPolicyIds = Set.copyOf(allowedPolicyIds);
    for (String id : allowedPolicyIds) {
      if (!PassageScope.isPolicy(id)) {
        throw new IllegalArgumentException("not a policy passage id: " + id);
      }
    }
  }

  /** Shared regulations only: the CLI, the evaluation harness, and reviews without policies. */
  public static KnowledgeScope none(OrgId orgId) {
    return new KnowledgeScope(orgId, Set.of());
  }

  /** The session's scope; a snapshot of another organization is refused. */
  public static KnowledgeScope of(OrgId orgId, OrgKnowledge knowledge) {
    if (knowledge.isEmpty()) {
      return none(orgId);
    }
    if (!knowledge.orgId().equals(orgId)) {
      throw new IllegalArgumentException("the knowledge snapshot belongs to another organization");
    }
    return new KnowledgeScope(orgId, knowledge.passageIds());
  }

  public boolean hasPolicies() {
    return !allowedPolicyIds.isEmpty();
  }

  /** A shared passage always; an organization passage only if it is in this session's snapshot. */
  public boolean allows(String chunkId) {
    return PassageScope.of(chunkId) == PassageScope.SHARED || allowedPolicyIds.contains(chunkId);
  }
}
