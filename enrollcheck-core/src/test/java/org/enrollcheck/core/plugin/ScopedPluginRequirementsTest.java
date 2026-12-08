package org.enrollcheck.core.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;

/** KL-04, KL-05: a session's plugin carries its organization's requirement changes, merged once. */
class ScopedPluginRequirementsTest {

  static final OrgId ORG = OrgId.random();
  static final Passage POLICY = new Passage("policy:doc-1#1", "Guests", "Keep a guest pass.", "Rules");
  static final OrgRequirements ADDED = OrgRequirements.of(ORG, FakePlugin.ID, List.of(
      new OrgRequirement.Added("o-1", "ORG-1", "Guest pass on file", "guest_pass", POLICY.chunkId())));

  @Test
  void withoutKnowledgeOrChangesItIsThePluginItself() {
    var plugin = new FakePlugin();
    assertThat(ScopedPlugin.of(plugin, ORG, OrgKnowledge.NONE, OrgRequirements.NONE)).isSameAs(plugin);
    assertThat(ScopedPlugin.forView(plugin, OrgRequirements.NONE)).isSameAs(plugin);
  }

  @Test
  void theMergedRequirementsAreComputedOnceAndIncludeTheAddedOne() {
    var scoped = ScopedPlugin.of(new FakePlugin(), ORG, OrgKnowledge.of(ORG, FakePlugin.ID, List.of(POLICY)), ADDED);
    assertThat(scoped.requirements()).isSameAs(scoped.requirements());
    assertThat(scoped.requirements().requirements()).extracting(r -> r.id())
        .containsExactly("FP-01", "FP-02", "FP-03", "ORG-1");
    assertThat(ScopedPlugin.requirementsOf(scoped)).isEqualTo(ADDED);
    assertThat(ScopedPlugin.bare(scoped).requirements().requirements()).hasSize(3);
    assertThat(scoped.corpus().passage(POLICY.chunkId())).isPresent();
  }

  @Test
  void requirementsOfAnotherOrganizationOrChecklistAreRefused() {
    var knowledge = OrgKnowledge.of(ORG, FakePlugin.ID, List.of(POLICY));
    assertThatThrownBy(() -> ScopedPlugin.of(new FakePlugin(), OrgId.random(), OrgKnowledge.NONE, ADDED))
        .hasMessageContaining("requirement snapshot");
    var otherChecklist = OrgRequirements.of(ORG, "another", ADDED.changes());
    assertThatThrownBy(() -> ScopedPlugin.of(new FakePlugin(), ORG, knowledge, otherChecklist))
        .hasMessageContaining("requirement snapshot");
    assertThatThrownBy(() -> ScopedPlugin.forView(new FakePlugin(), otherChecklist))
        .hasMessageContaining("another checklist");
  }

  @Test
  void aViewPluginHasTheChangesButNoPolicies() {
    var view = ScopedPlugin.forView(new FakePlugin(), ADDED);
    assertThat(view.requirements().requirement("ORG-1")).isPresent();
    assertThat(ScopedPlugin.hasPolicies(view)).isFalse();
    assertThat(view.corpus().passages()).isEqualTo(new FakePlugin().corpus().passages());
  }

  @Test
  void aSnapshotRoundTripsAsJson() throws Exception {
    var both = OrgRequirements.of(ORG, FakePlugin.ID, List.of(ADDED.changes().get(0),
        new OrgRequirement.Tightened("o-2", "FP-03", "expiry", "issueDate", "years", "months", 18, POLICY.chunkId())));
    var type = new com.fasterxml.jackson.core.type.TypeReference<List<OrgRequirement>>() {};
    String json = Json.mapper().writerFor(type).writeValueAsString(both.changes());
    assertThat(json).contains("\"type\":\"ADD\"").contains("\"type\":\"TIGHTEN\"");
    List<OrgRequirement> back = Json.mapper().readValue(json, type);
    assertThat(back).isEqualTo(both.changes());
  }
}
