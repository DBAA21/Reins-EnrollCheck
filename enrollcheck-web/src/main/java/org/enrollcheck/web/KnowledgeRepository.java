package org.enrollcheck.web;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.core.files.FileStore;
import org.enrollcheck.core.knowledge.PassageScope;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyPassage;
import org.enrollcheck.core.store.PolicyStore;
import org.springframework.stereotype.Component;

/**
 * The web app's one way to an organization's policy documents and their files (TI-01, KL-01, KL-02): every call is
 * scoped to one organization, which callers take from the signed-in user (CurrentOrg, TI-02). Another organization's
 * document is simply not found. The indexer's cross-organization queue is not reachable from here (review finding 11).
 */
@Component
public class KnowledgeRepository {

  private final PolicyStore store;
  private final FileStore files;

  public KnowledgeRepository(PolicyStore store, FileStore files) {
    this.store = store;
    this.files = files;
  }

  /** The organization's listed documents, newest first; never REMOVING or REMOVED (review finding 8). */
  public List<PolicyDocument> list(OrgId orgId) {
    return store.list(orgId);
  }

  /** One document of the organization in any status, tombstones included; empty for a malformed id. */
  public Optional<PolicyDocument> find(OrgId orgId, String documentId) {
    return uuid(documentId).flatMap(id -> store.find(orgId, id));
  }

  public List<PolicyPassage> readyPassages(OrgId orgId, String pluginId) {
    return store.readyPassages(orgId, pluginId);
  }

  /** KL-02: hides the document at once; the indexer removes its passages, chunks and file. */
  public boolean requestRemoval(OrgId orgId, String documentId) {
    return uuid(documentId).map(id -> store.requestRemoval(orgId, id)).orElse(false);
  }

  /**
   * KL-02, KL-04: as above, refused while an active requirement change cites the document; active changes {@code
   * superseded} accepts are retired instead. A malformed id is not found.
   */
  public PolicyStore.Removal requestRemoval(OrgId orgId, String documentId,
      java.util.function.Predicate<org.enrollcheck.core.store.RequirementOverride> superseded) {
    return uuid(documentId).map(id -> store.requestRemoval(orgId, id, superseded))
        .orElse(new PolicyStore.Removal.NotFound());
  }

  /** Stores the file under the organization and records the QUEUED document. */
  public void add(PolicyDocument document, byte[] content) {
    files.put(document.orgId().toString(), document.fileKey(), content);
    try {
      store.add(document);
    } catch (RuntimeException e) {
      files.delete(document.orgId().toString(), document.fileKey());
      throw e;
    }
  }

  /**
   * FR-28, UI-14 (review finding 4): which organization policy citations resolve in this organization's views. A
   * policy chunkId resolves when its document belongs to the organization and the plugin, removed ones included
   * (owner decision: an old report keeps "Your policy"). Another organization's id never does.
   */
  public ApiViews.PolicyCitations citations(OrgId orgId, String pluginId) {
    return chunkId -> {
      if (!PassageScope.isPolicy(chunkId)) {
        return false;
      }
      return find(orgId, PassageScope.documentIdOf(chunkId)).filter(d -> d.pluginId().equals(pluginId)).isPresent();
    };
  }

  static Optional<UUID> uuid(String id) {
    try {
      return id == null ? Optional.empty() : Optional.of(UUID.fromString(id));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
