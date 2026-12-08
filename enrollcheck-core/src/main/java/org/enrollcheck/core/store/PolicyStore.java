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

  /**
   * KL-02, KL-04: the result of a removal request. CITED: active requirement changes still cite the document, and it
   * stays; REMOVED: it is REMOVING now, and the changes that cited it but no longer applied were retired.
   */
  sealed interface Removal {
    record Removed(List<RequirementOverride> retired) implements Removal {}

    record NotFound() implements Removal {}

    record Cited(List<RequirementOverride> citing) implements Removal {}
  }

  /**
   * As {@link #requestRemoval(OrgId, UUID)}, refused while an active requirement change cites the document. Active
   * changes {@code superseded} accepts (they no longer apply to the current plugin) don't refuse it; they are retired
   * with removedBy "superseded" in the same transaction. Without requirement changes in the store, the plain removal.
   */
  default Removal requestRemoval(OrgId orgId, UUID documentId,
      java.util.function.Predicate<RequirementOverride> superseded) {
    return requestRemoval(orgId, documentId) ? new Removal.Removed(List.of()) : new Removal.NotFound();
  }

  /** The organization's READY passages for one plugin, in document then passage order. */
  List<PolicyPassage> readyPassages(OrgId orgId, String pluginId);

  /** KL-03: the snapshot a review of this organization and plugin takes at submit. */
  default OrgKnowledge snapshot(OrgId orgId, String pluginId) {
    return OrgKnowledge.of(orgId, pluginId, readyPassages(orgId, pluginId).stream().map(PolicyPassage::passage)
        .toList());
  }
}
