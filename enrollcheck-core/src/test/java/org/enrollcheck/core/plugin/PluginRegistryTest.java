package org.enrollcheck.core.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.enrollcheck.core.spi.CandidateFinding;
import org.enrollcheck.core.spi.Corpus;
import org.enrollcheck.core.spi.PacketFacts;
import org.enrollcheck.core.spi.ReviewRule;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.Test;

/** FR-02: plugins are found through ServiceLoader; unknown ids are absent; inconsistent plugins fail fast. */
class PluginRegistryTest {

  @Test
  void serviceLoaderFindsTheTestPlugin() {
    var registry = PluginRegistry.fromClasspath();
    assertThat(registry.find(FakePlugin.ID)).isPresent();
    assertThat(registry.find("no-such-plugin")).isEmpty();
  }

  @Test
  void unresolvedCitationIsRejected() {
    var broken = new FakePlugin() {
      @Override
      public Corpus corpus() {
        return Corpus.fromMarkdown("permit-rules", "## Section 1 Identity\ntext");
      }
    };
    assertThatThrownBy(() -> new PluginRegistry(List.of(broken)))
        .hasMessageContaining("FP-02 cites unknown chunk permit-rules#section-2-visitors");
  }

  @Test
  void ruleForUnknownRequirementIsRejected() {
    ReviewRule stray = new ReviewRule() {
      public String ruleId() { return "stray"; }
      public String requirementId() { return "NOPE"; }
      public List<CandidateFinding> evaluate(PacketFacts facts) { return List.of(); }
    };
    assertThatThrownBy(() -> new PluginRegistry(List.of(new FakePlugin(List.of(stray), Set.of()))))
        .hasMessageContaining("rule stray points to unknown requirement NOPE");
  }

  @Test
  void duplicatePluginIdsAreRejected() {
    assertThatThrownBy(() -> new PluginRegistry(List.of(new FakePlugin(), new FakePlugin())))
        .hasMessageContaining("two plugins share the id fake-permit");
  }
}
