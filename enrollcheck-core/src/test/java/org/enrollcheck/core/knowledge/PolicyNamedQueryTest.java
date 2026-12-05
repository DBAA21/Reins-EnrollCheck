package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** KR-05, KL-03, KL-06: organization policy queries are org-scoped and never touch the shared regulations. */
class PolicyNamedQueryTest {

  private static String code(NamedQuery q) {
    return q.cypher().lines().filter(l -> !l.strip().startsWith("//")).collect(Collectors.joining("\n"));
  }

  static List<NamedQuery> policyQueries() {
    return Arrays.stream(NamedQuery.values()).filter(q -> code(q).contains(":PolicyChunk")).toList();
  }

  @Test
  void thePolicyQueriesExist() {
    assertThat(policyQueries()).contains(NamedQuery.UPSERT_POLICY_CHUNKS, NamedQuery.DELETE_STALE_POLICY_CHUNKS,
        NamedQuery.DELETE_POLICY_DOCUMENT, NamedQuery.SEARCH_POLICIES, NamedQuery.COUNT_POLICY_CHUNKS);
    assertThat(Arrays.stream(NamedQuery.values()).filter(q -> q.kind() == NamedQuery.Kind.POLICY))
        .allSatisfy(q -> assertThat(policyQueries()).contains(q));
  }

  @Test
  void everyPolicyQueryTakesTheOrganizationAndFiltersOnIt() {
    for (NamedQuery q : policyQueries()) {
      if (q.kind() == NamedQuery.Kind.SCHEMA) {
        continue;
      }
      assertThat(q.params()).as(q.name()).contains("orgId");
      assertThat(code(q)).as(q.name()).containsAnyOf("orgId: $orgId", "$orgId + '|'");
    }
  }

  @Test
  void policyQueriesNeverTouchRegulationChunksAndRegulationQueriesNeverTouchPolicies() {
    for (NamedQuery q : NamedQuery.values()) {
      String c = code(q);
      assertThat(c.contains(":PolicyChunk") && c.contains("RegulationChunk")).as(q.name()).isFalse();
      assertThat(c.contains("regulation_chunk_embedding") && c.contains(":PolicyChunk")).as(q.name()).isFalse();
    }
  }

  @Test
  void theSearchFiltersOrganizationPluginAndSnapshotBeforeRanking() {
    String c = code(NamedQuery.SEARCH_POLICIES);
    int match = c.indexOf("MATCH (c:PolicyChunk {orgId: $orgId, pluginId: $pluginId})");
    int allowed = c.indexOf("c.passageId IN $allowed");
    assertThat(match).isGreaterThanOrEqualTo(0);
    assertThat(allowed).isGreaterThan(match);
    assertThat(allowed).isLessThan(c.indexOf("ORDER BY")).isLessThan(c.indexOf("LIMIT"));
    assertThat(NamedQuery.SEARCH_POLICIES.toolVisible()).isFalse();
  }

  @Test
  void theGraphWritesPolicyQueriesButReadsRefuseThem() {
    var graph = new Neo4jGraph(null);
    assertThatThrownBy(() -> graph.read(NamedQuery.DELETE_POLICY_DOCUMENT, Map.of("orgId", "o", "documentId", "d")))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not READ");
    // A POLICY write passes the kind check and fails only later, on the missing driver.
    assertThatThrownBy(() -> graph.write(NamedQuery.DELETE_POLICY_DOCUMENT, Map.of("orgId", "o", "documentId", "d")))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> graph.write(NamedQuery.SEARCH_POLICIES, Map.of()))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a write query");
  }
}
