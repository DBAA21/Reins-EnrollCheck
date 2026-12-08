package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** DR-16, KR-07: the offboarding deletes are named queries scoped by the orgId, reachable only through deleteBatch. */
class OffboardNamedQueryTest {

  private static String code(NamedQuery q) {
    return q.cypher().lines().filter(l -> !l.strip().startsWith("//")).collect(Collectors.joining("\n"));
  }

  @Test
  void everyOffboardQueryIsScopedByTheOrganizationAndBatched() {
    var offboard = Arrays.stream(NamedQuery.values()).filter(q -> q.kind() == NamedQuery.Kind.OFFBOARD).toList();
    assertThat(offboard).hasSize(3);
    for (NamedQuery q : offboard) {
      assertThat(q.params()).as(q.name()).containsExactlyInAnyOrder("orgId", "limit");
      assertThat(code(q)).as(q.name()).containsAnyOf("{orgId: $orgId}", "n.orgId = $orgId")
          .contains("LIMIT $limit").contains("DETACH DELETE").contains("AS deleted")
          .doesNotContain("RegulationChunk").doesNotContain("Requirement");
    }
    assertThat(code(NamedQuery.COUNT_ORG_NODES)).contains("{orgId: $orgId}");
    assertThat(NamedQuery.COUNT_ORG_NODES.toolVisible()).isFalse();
  }

  @Test
  void onlyDeleteBatchRunsThem() {
    var graph = new Neo4jGraph(null);
    var params = Map.<String, Object>of("orgId", "o", "limit", 1L);
    assertThatThrownBy(() -> graph.write(NamedQuery.OFFBOARD_DELETE_ORG_NODES, params))
        .hasMessageContaining("not a write query");
    assertThatThrownBy(() -> graph.read(NamedQuery.OFFBOARD_DELETE_ORG_NODES, params))
        .hasMessageContaining("not READ");
    assertThatThrownBy(() -> graph.deleteBatch(NamedQuery.DELETE_POLICY_DOCUMENT, Map.of("orgId", "o",
        "documentId", "d"))).hasMessageContaining("not OFFBOARD");
    // An OFFBOARD query passes the kind check and fails only later, on the missing driver.
    assertThatThrownBy(() -> graph.deleteBatch(NamedQuery.OFFBOARD_DELETE_ORG_NODES, params))
        .isInstanceOf(NullPointerException.class);
  }
}
