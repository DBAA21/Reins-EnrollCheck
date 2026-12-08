package org.enrollcheck.core.knowledge;

import java.util.Map;
import org.enrollcheck.core.offboarding.OrgGraph;
import org.enrollcheck.core.store.OrgId;

/**
 * DR-16: one organization's nodes in Neo4j, deleted through the OFFBOARD named queries only: its policy chunks, its
 * packet nodes, then any other node carrying its orgId. Blocking.
 */
public final class Neo4jOrgGraph implements OrgGraph {

  private final Neo4jGraph graph;

  public Neo4jOrgGraph(Neo4jGraph graph) {
    this.graph = graph;
  }

  @Override
  public long deleteBatch(OrgId orgId, int limit) {
    Map<String, Object> params = Map.of("orgId", orgId.toString(), "limit", (long) limit);
    long deleted = graph.deleteBatch(NamedQuery.OFFBOARD_DELETE_POLICY_CHUNKS, params);
    if (deleted == 0) {
      deleted = graph.deleteBatch(NamedQuery.OFFBOARD_DELETE_PACKET_NODES, params);
    }
    if (deleted == 0) {
      deleted = graph.deleteBatch(NamedQuery.OFFBOARD_DELETE_ORG_NODES, params);
    }
    return deleted;
  }

  @Override
  public long remaining(OrgId orgId) {
    return graph.read(NamedQuery.COUNT_ORG_NODES, Map.of("orgId", orgId.toString())).stream()
        .findFirst().map(r -> ((Number) r.values().get("nodes")).longValue()).orElse(0L);
  }
}
