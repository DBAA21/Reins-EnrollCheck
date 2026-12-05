package org.enrollcheck.core.knowledge;

import org.enrollcheck.core.store.OrgId;

/**
 * Where one organization's policy chunks are indexed for search (KL-01, KL-02). Every call is for one organization;
 * nothing here can touch another organization's chunks or the shared regulations. Implementations block; callers run
 * them off actor threads.
 */
public interface PolicyIndex {

  /**
   * Indexes one document's chunks for {@code pluginId}, replacing what was indexed for it before. Idempotent: the same
   * result gives the same chunks.
   */
  void index(OrgId orgId, String pluginId, String documentId, PolicyChunker.Result result);

  /** Removes every chunk of one document; it is never searched again. Removing a missing document does nothing. */
  void remove(OrgId orgId, String documentId);

  /** How many chunks of one document are indexed. */
  int chunkCount(OrgId orgId, String documentId);
}
