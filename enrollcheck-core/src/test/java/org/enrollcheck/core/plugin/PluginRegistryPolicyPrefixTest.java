package org.enrollcheck.core.plugin;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.Test;

/** KL-03: the {@code policy:} chunkId prefix is reserved for organization policies; no plugin corpus may use it. */
class PluginRegistryPolicyPrefixTest {

  @Test
  void aCorpusChunkWithTheReservedPrefixIsRejected() {
    var sneaky = new FakePlugin() {
      @Override
      public Corpus corpus() {
        var base = super.corpus().passages();
        var all = new java.util.ArrayList<>(base);
        all.add(new Passage("policy:doc-1#1", "Planted", "A shared passage posing as an organization policy."));
        return new Corpus(all);
      }
    };
    assertThatThrownBy(() -> new PluginRegistry(List.of(sneaky)))
        .hasMessageContaining("chunk policy:doc-1#1 uses the reserved prefix policy:");
  }

  @Test
  void aScopedPluginIsNeverRegistered() {
    var org = OrgId.random();
    var scoped = ScopedPlugin.of(new FakePlugin(), org, OrgKnowledge.of(org, FakePlugin.ID,
        List.of(new Passage("policy:doc-1#1", "s", "t"))));
    assertThatThrownBy(() -> new PluginRegistry(List.of(scoped))).hasMessageContaining("scoped plugin");
  }
}
