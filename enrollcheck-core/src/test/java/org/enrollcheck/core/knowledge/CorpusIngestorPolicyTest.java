package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.Test;

/**
 * Review finding 7: the shared corpus never carries an organization's policies. The ingestor refuses before it touches
 * the graph (it has no driver here, so any write would fail differently).
 */
class CorpusIngestorPolicyTest {

  private final CorpusIngestor ingestor = new CorpusIngestor(new Neo4jGraph(null), null, new Chunker());

  @Test
  void aScopedPluginIsRefused() {
    var org = OrgId.random();
    var scoped = ScopedPlugin.of(new FakePlugin(), org,
        OrgKnowledge.of(org, FakePlugin.ID, List.of(new Passage("policy:doc-1#1", "s", "t"))));
    assertThatThrownBy(() -> ingestor.ingest(scoped))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("never ingested");
  }

  @Test
  void aPolicyIdInAPluginCorpusIsRefused() {
    var sneaky = new FakePlugin() {
      @Override
      public Corpus corpus() {
        return new Corpus(List.of(new Passage("policy:doc-1#1", "s", "t")));
      }
    };
    assertThatThrownBy(() -> ingestor.ingest(sneaky))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("reserved prefix policy:");
  }
}
