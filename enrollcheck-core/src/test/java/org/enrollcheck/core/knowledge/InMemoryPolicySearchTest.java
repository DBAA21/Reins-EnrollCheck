package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.Test;

/** KL-03 in memory: shared + own, own only, and only the snapshot ids of the session's own organization. */
class InMemoryPolicySearchTest {

  static final OrgId ORG = OrgId.random();
  static final Passage BADGE = new Passage("policy:doc-1#1", "Badges", "Every holder wears a badge at the desk.", "Rules");
  static final Passage FORM = new Passage("policy:doc-1#2", "Forms", "The request form is signed in blue ink.", "Rules");

  final InMemoryKnowledgeStore store = new InMemoryKnowledgeStore(
      ScopedPlugin.of(new FakePlugin(), ORG, OrgKnowledge.of(ORG, FakePlugin.ID, List.of(BADGE, FORM))));

  static List<String> ids(List<ScoredPassage> hits) {
    return hits.stream().map(h -> h.passage().chunkId()).toList();
  }

  @Test
  void sharedSearchNeverReturnsPolicies() {
    assertThat(ids(store.search(FakePlugin.ID, "request form signed badge holder", 10)))
        .isNotEmpty().noneMatch(PassageScope::isPolicy);
  }

  @Test
  void sharedPlusOwnRanksBothTogether() {
    var scope = new KnowledgeScope(ORG, Set.of(BADGE.chunkId(), FORM.chunkId()));
    var hits = ids(store.search(scope, FakePlugin.ID, "request form signed", 10));
    assertThat(hits).contains("permit-rules#section-3-requests", FORM.chunkId());
  }

  @Test
  void ownOnlyReturnsOnlySnapshotIdsOfTheSessionsOrganization() {
    var onlyBadge = new KnowledgeScope(ORG, Set.of(BADGE.chunkId()));
    assertThat(ids(store.searchPolicies(onlyBadge, FakePlugin.ID, "request form signed badge", 10)))
        .containsExactly(BADGE.chunkId());
    var otherOrg = new KnowledgeScope(OrgId.random(), Set.of(BADGE.chunkId(), FORM.chunkId()));
    assertThat(store.searchPolicies(otherOrg, FakePlugin.ID, "request form signed badge", 10)).isEmpty();
    assertThat(store.searchPolicies(KnowledgeScope.none(ORG), FakePlugin.ID, "badge", 10)).isEmpty();
    assertThat(store.searchPolicies(onlyBadge, "another-plugin", "badge", 10)).isEmpty();
  }

  @Test
  void policiesForSearchesWithTheRequirementDescriptions() {
    var scope = new KnowledgeScope(ORG, Set.of(BADGE.chunkId(), FORM.chunkId()));
    // FP-03: "Request form on file and signed".
    assertThat(ids(store.policiesFor(scope, FakePlugin.ID, Set.of("FP-03"), 4))).first().isEqualTo(FORM.chunkId());
  }

  @Test
  void anUnscopedStoreHasNoPolicies() {
    var plain = new InMemoryKnowledgeStore(new FakePlugin());
    assertThat(plain.searchPolicies(new KnowledgeScope(ORG, Set.of(BADGE.chunkId())), FakePlugin.ID, "badge", 4))
        .isEmpty();
  }
}
