package org.enrollcheck.core.knowledge;

import java.util.List;
import java.util.Set;

/**
 * Regulation passages for retrieval (FR-08). Every call is filtered by plugin, so one domain never
 * sees another's regulations (KR-03). Implementations may block; callers run them on the blocking
 * dispatcher. The Neo4j-backed implementation arrives in M2.
 */
public interface KnowledgeStore {

  /** The passages the given requirements cite. */
  List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds);

  /** Top-k passages for free text. */
  List<ScoredPassage> search(String pluginId, String text, int k);
}
