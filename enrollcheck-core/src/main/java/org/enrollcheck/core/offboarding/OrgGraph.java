package org.enrollcheck.core.offboarding;

import org.enrollcheck.core.store.OrgId;

/**
 * DR-16: an organization's nodes in the knowledge graph (packets, their applicants and documents, policy chunks, and
 * any other node tagged with its id). The shared regulations carry no organization and are never touched. Blocking.
 */
public interface OrgGraph {

  /** Deletes at most {@code limit} of the organization's nodes with their relationships; answers how many. */
  long deleteBatch(OrgId orgId, int limit);

  /** How many nodes still carry the organization's id. */
  long remaining(OrgId orgId);
}
