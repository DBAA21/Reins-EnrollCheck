package org.enrollcheck.core.knowledge;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.core.store.OrgId;

/**
 * Policy chunks in memory, for unit tests and runs without Neo4j. Search in memory reads the session's snapshot
 * (InMemoryKnowledgeStore), so this only keeps what was indexed, per organization and document.
 */
public final class InMemoryPolicyIndex implements PolicyIndex {

  private final Map<String, List<Chunk>> chunks = new ConcurrentHashMap<>();

  private static String key(OrgId orgId, String documentId) {
    return orgId + "|" + documentId;
  }

  @Override
  public void index(OrgId orgId, String pluginId, String documentId, PolicyChunker.Result result) {
    PassageScope.checkDocumentId(documentId);
    chunks.put(key(orgId, documentId), List.copyOf(result.chunks()));
  }

  @Override
  public void remove(OrgId orgId, String documentId) {
    chunks.remove(key(orgId, documentId));
  }

  @Override
  public int chunkCount(OrgId orgId, String documentId) {
    return chunks.getOrDefault(key(orgId, documentId), List.of()).size();
  }
}
