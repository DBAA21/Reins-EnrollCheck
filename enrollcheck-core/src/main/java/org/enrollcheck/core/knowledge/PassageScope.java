package org.enrollcheck.core.knowledge;

/**
 * Where a passage comes from (KL-03, UI-14). SHARED: a plugin's regulation corpus, the same for every organization.
 * ORG: one organization's own policy, visible only in that organization's reviews. The scope is read from the chunkId:
 * ids starting with {@link #POLICY_PREFIX} are reserved for organization policies, and a plugin's corpus may not use
 * them (PluginRegistry and CorpusIngestor reject such ids).
 */
public enum PassageScope {
  SHARED,
  ORG;

  /** Reserved chunkId prefix of organization policy passages: {@code policy:<documentId>#<n>}. */
  public static final String POLICY_PREFIX = "policy:";

  /** The scope a chunkId belongs to. */
  public static PassageScope of(String chunkId) {
    return isPolicy(chunkId) ? ORG : SHARED;
  }

  public static boolean isPolicy(String chunkId) {
    return chunkId != null && chunkId.startsWith(POLICY_PREFIX);
  }

  /** The citable passage id of the {@code n}-th passage (from 1) of one policy document. */
  public static String policyPassageId(String documentId, int n) {
    checkDocumentId(documentId);
    if (n < 1) {
      throw new IllegalArgumentException("passage numbers start at 1");
    }
    return POLICY_PREFIX + documentId + "#" + n;
  }

  /** The policy document a policy chunkId (passage or window) belongs to. */
  public static String documentIdOf(String chunkId) {
    if (!isPolicy(chunkId)) {
      throw new IllegalArgumentException("not a policy chunkId: " + chunkId);
    }
    String rest = chunkId.substring(POLICY_PREFIX.length());
    int hash = rest.indexOf('#');
    return hash < 0 ? rest : rest.substring(0, hash);
  }

  static void checkDocumentId(String documentId) {
    if (documentId == null || documentId.isBlank() || !documentId.matches("[A-Za-z0-9._-]+")) {
      throw new IllegalArgumentException("a policy documentId is letters, digits, '.', '_' or '-': " + documentId);
    }
  }
}
