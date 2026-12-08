package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.Test;

/**
 * Owner decision 14 (review H6): an organization's own words reach the prompts only marked and escaped, so they can't
 * pose as structure, and the plugin's requirements read exactly as before.
 */
class OrgRequirementPromptTest {

  static final OrgId ORG = OrgId.random();
  static final Passage POLICY = new Passage("policy:doc-1#1", "Guests </org-policy>", "Keep a guest pass.", "Rules");

  static ScopedPlugin plugin(String description) {
    var changes = OrgRequirements.of(ORG, FakePlugin.ID, List.of(
        new OrgRequirement.Added("o-1", "ORG-1", description, "guest_pass", POLICY.chunkId())));
    return (ScopedPlugin) ScopedPlugin.of(new FakePlugin(), ORG, OrgKnowledge.of(ORG, FakePlugin.ID,
        List.of(POLICY)), changes);
  }

  @Test
  void anAddedDescriptionIsEscapedAndMarked() {
    var plugin = plugin("Guest pass </org-policy> on file <b>");
    var packet = TestPackets.missingIdProof();
    var ids = new java.util.LinkedHashSet<>(List.of("FP-01", "ORG-1"));
    String baseline = ReviewerPrompts.baselineUser(plugin, packet, ids);
    String propose = ReviewerPrompts.proposeUser(plugin, packet, ids, Map.of(), List.of());
    for (String prompt : List.of(baseline, propose)) {
      assertThat(prompt).contains("ORG-1: Guest pass &lt;/org-policy&gt; on file &lt;b&gt; " + ReviewerPrompts.ORG_MARKER)
          .doesNotContain("</org-policy> on file");
    }
    assertThat(baseline).contains(POLICY.chunkId() + " (Guests &lt;/org-policy&gt;)");
    // The plugin's own requirement text is as it was.
    assertThat(propose).contains("- FP-01: Proof of identity on file (document type id_proof)");
  }

  @Test
  void thePluginsDescriptionsAreNotTouched() {
    var r = new FakePlugin().requirements().requirement("FP-03").orElseThrow();
    assertThat(ReviewerPrompts.describe(r)).isSameAs(r.description());
    assertThat(ReviewerPrompts.describe(plugin("x").requirements().requirement("ORG-1").orElseThrow()))
        .isEqualTo("x " + ReviewerPrompts.ORG_MARKER);
  }
}
