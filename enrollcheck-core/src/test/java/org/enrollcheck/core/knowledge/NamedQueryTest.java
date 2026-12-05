package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** KR-07: every Cypher statement is a fixed resource with declared parameters. */
class NamedQueryTest {

  private static final Pattern PARAM = Pattern.compile("\\$([A-Za-z_][A-Za-z0-9_]*)");
  private static final Pattern WRITE_CLAUSE =
      Pattern.compile("\\b(CREATE|MERGE|DELETE|DETACH|SET|REMOVE|DROP|LOAD\\s+CSV|FOREACH)\\b|\\bdb\\.create\\.",
          Pattern.CASE_INSENSITIVE);

  private static String code(NamedQuery q) {
    return q.cypher().lines().filter(l -> !l.strip().startsWith("//")).collect(Collectors.joining("\n"));
  }

  @Test
  void everyQueryUsesExactlyItsDeclaredParameters() {
    for (NamedQuery q : NamedQuery.values()) {
      Set<String> used = PARAM.matcher(code(q)).results().map(m -> m.group(1)).collect(Collectors.toSet());
      assertThat(used).as(q.name()).isEqualTo(q.params());
    }
  }

  @Test
  void readQueriesNeverWrite() {
    for (NamedQuery q : NamedQuery.values()) {
      if (q.kind() == NamedQuery.Kind.READ) {
        assertThat(WRITE_CLAUSE.matcher(code(q)).find()).as(q.name()).isFalse();
      }
    }
  }

  @Test
  void onlyReadQueriesAreToolVisible() {
    for (NamedQuery q : NamedQuery.values()) {
      if (q.toolVisible()) {
        assertThat(q.kind()).as(q.name()).isEqualTo(NamedQuery.Kind.READ);
      }
    }
    assertThat(Set.of(NamedQuery.values()).stream().filter(NamedQuery::toolVisible))
        .containsExactlyInAnyOrder(NamedQuery.MISSING_DOCUMENTS, NamedQuery.REQUIREMENTS_FOR, NamedQuery.CITATIONS_FOR);
  }

  @Test
  void missingOrExtraParametersAreRejected() {
    assertThatThrownBy(() -> NamedQuery.MISSING_DOCUMENTS.check(Map.of("pluginId", "p")))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[orgId, packetId, pluginId]");
    assertThatThrownBy(() -> NamedQuery.MISSING_DOCUMENTS.check(
        Map.of("pluginId", "p", "packetId", "x", "cypher", "MATCH (n) DETACH DELETE n")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aStoreRefusesNonToolQueries() {
    var store = new InMemoryKnowledgeStore(new org.enrollcheck.core.testkit.FakePlugin());
    assertThatThrownBy(() -> store.query(NamedQuery.LOAD_PACKET, Map.of()))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a tool query");
  }

  @Test
  void theVectorIndexMatchesTheEmbedderDimension() {
    assertThat(NamedQuery.SCHEMA_VECTOR_INDEX.cypher()).contains("`vector.dimensions`: " + MiniLmEmbedder.DIMENSION);
  }
}
