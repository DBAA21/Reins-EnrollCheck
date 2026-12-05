package org.enrollcheck.core.store;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.core.knowledge.OrgKnowledge;

/**
 * An organization's policy documents and passages (KL-01, KL-02, KL-03, TI-01). Every call is scoped to one
 * organization; this is what web controllers use. The indexer's cross-organization work goes through
 * {@link PolicyJobs}, which controllers never get (review finding 11).
 */
public interface PolicyStore {

  /** Records a new QUEUED document. */
  void add(PolicyDocument document);

  /** The organization's listed documents (not REMOVING or REMOVED), newest first. */
  List<PolicyDocument> list(OrgId orgId);

  /** One document of the organization, in any status, tombstones included. */
  Optional<PolicyDocument> find(OrgId orgId, UUID documentId);

  /**
   * KL-02: marks the document REMOVING, which hides it and its passages at once; the indexer then deletes its
   * passages, chunks and file and leaves a REMOVED tombstone. REMOVING wins over a running indexing attempt, whose
   * result is then discarded. Answers false when the organization has no such listed document (another
   * organization's id, or one already being removed).
   */
  boolean requestRemoval(OrgId orgId, UUID documentId);

  /** The organization's READY passages for one plugin, in document then passage order. */
  List<PolicyPassage> readyPassages(OrgId orgId, String pluginId);

  /** KL-03: the snapshot a review of this organization and plugin takes at submit. */
  default OrgKnowledge snapshot(OrgId orgId, String pluginId) {
    return OrgKnowledge.of(orgId, pluginId, readyPassages(orgId, pluginId).stream().map(PolicyPassage::passage)
        .toList());
  }
}
