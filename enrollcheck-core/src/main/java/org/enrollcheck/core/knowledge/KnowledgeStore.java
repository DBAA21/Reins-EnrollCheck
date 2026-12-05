package org.enrollcheck.core.knowledge;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.api.model.Packet;

/**
 * Regulation passages and graph facts for retrieval (FR-08, SPEC section 6). Every call is filtered
 * by plugin, so one domain never sees another's regulations (KR-03), and every packet node and packet query by
 * organization, so one organization never sees another's packets (TI-04). Implementations may block;
 * callers run them on the blocking dispatcher.
 */
public interface KnowledgeStore {

  /** The passages the given requirements cite. */
  List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds);

  /** Top-k passages for free text. */
  List<ScoredPassage> search(String pluginId, String text, int k);

  /**
   * KL-03: top-k over the shared regulations and the session's own organization policies together (the search tool).
   * Policy hits are only of {@code scope.orgId()} and only ids in {@code scope.allowedPolicyIds()}. Without policies
   * in scope this is {@link #search(String, String, int)}.
   */
  default List<ScoredPassage> search(KnowledgeScope scope, String pluginId, String text, int k) {
    if (!scope.hasPolicies()) {
      return search(pluginId, text, k);
    }
    return merge(search(pluginId, text, k), searchPolicies(scope, pluginId, text, k), k);
  }

  /** KL-03: top-k of the session's own organization policies only. Empty without policies in scope. */
  default List<ScoredPassage> searchPolicies(KnowledgeScope scope, String pluginId, String text, int k) {
    return List.of();
  }

  /**
   * KL-03: top-k organization policies for the given requirements (the review's retrieval step), searched with the
   * requirements' descriptions. Empty without policies in scope.
   */
  default List<ScoredPassage> policiesFor(KnowledgeScope scope, String pluginId, Set<String> requirementIds, int k) {
    return List.of();
  }

  /** The search text for {@link #policiesFor}: the descriptions of the given requirements, in plugin order. */
  static String requirementsText(org.enrollcheck.api.EnrollCheckPlugin plugin, Set<String> requirementIds) {
    StringBuilder sb = new StringBuilder();
    for (var r : plugin.requirements().requirements()) {
      if (requirementIds.contains(r.id())) {
        sb.append(r.description()).append('\n');
      }
    }
    return sb.toString().strip();
  }

  /** Two hit lists ranked together: score descending, then chunkId; the first {@code k}. */
  static List<ScoredPassage> merge(List<ScoredPassage> a, List<ScoredPassage> b, int k) {
    List<ScoredPassage> all = new java.util.ArrayList<>(a);
    all.addAll(b);
    return all.stream()
        .sorted(java.util.Comparator.comparingDouble(ScoredPassage::score).reversed()
            .thenComparing(sp -> sp.passage().chunkId()))
        .limit(Math.max(0, k))
        .toList();
  }

  /** The passages just before and after one passage in its source (KR-04), score 0. */
  List<ScoredPassage> neighbors(String pluginId, String chunkId);

  /**
   * Writes the packet, its documents and SUBJECT_TO edges to the applicable requirements (KR-06).
   * The only write a review makes; it never changes regulation nodes (KR-05).
   */
  void loadPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet, Set<String> applicableRequirementIds);

  /**
   * Runs one tool-visible named query (KR-07). Every parameter comes from code, never from the LLM.
   *
   * @throws IllegalArgumentException for a query that is not tool-visible or wrong parameters
   */
  List<GraphRow> query(NamedQuery query, Map<String, Object> params);

  /** Rejects anything but a tool-visible read query with exactly its declared parameters. */
  static void checkToolQuery(NamedQuery query, Map<String, Object> params) {
    if (!query.toolVisible()) {
      throw new IllegalArgumentException(query + " is not a tool query");
    }
    query.check(params);
  }
}
