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
