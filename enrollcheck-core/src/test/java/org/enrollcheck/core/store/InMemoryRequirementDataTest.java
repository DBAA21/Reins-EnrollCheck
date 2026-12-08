package org.enrollcheck.core.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.store.RequirementStore.NewAddition;
import org.enrollcheck.core.store.RequirementStore.NewTightening;
import org.enrollcheck.core.store.RequirementStore.Saved;
import org.junit.jupiter.api.Test;

/**
 * KL-04, KL-05, TI-01: the in-memory requirement store keeps the PostgreSQL store's contract (PgRequirementStoreIT):
 * ORG-n is never reused, a change cites the organization's own READY passage, one active value per check, undo keeps
 * the row, and a cited policy document can't be removed.
 */
class InMemoryRequirementDataTest {

  final InMemoryPolicyData policies = new InMemoryPolicyData();
  final InMemoryRequirementData store = new InMemoryRequirementData(policies);
  final OrgId a = OrgId.random();
  final OrgId b = OrgId.random();

  /** A READY policy document of {@code org} for plugin "p" with two passages; returns its first passage id. */
  String ready(OrgId org, String plugin) {
    UUID id = UUID.randomUUID();
    Instant now = Instant.parse("2026-12-01T00:00:00Z");
    policies.add(PolicyDocument.queued(id, org, plugin, "rules.md", "knowledge/" + id, 10, now, "dana"));
    var job = policies.claim(now, Duration.ofMinutes(5)).orElseThrow();
    policies.recordReady(job.document().id(), job.token(), List.of(
        new Passage("policy:" + id + "#1", "One", "Text one", "rules.md"),
        new Passage("policy:" + id + "#2", "Two", "Text two", "rules.md")), now);
    return "policy:" + id + "#1";
  }

  static UUID doc(String chunkId) {
    return UUID.fromString(chunkId.substring("policy:".length(), chunkId.indexOf('#')));
  }

  NewAddition addition(OrgId org, String chunk) {
    return new NewAddition(org, "p", "Our form on file", "form", chunk, "dana");
  }

  NewTightening tightening(OrgId org, long value, String chunk) {
    return new NewTightening(org, "p", "R-1", "expiry", "issueDate", "months", "months", 2, value, 12, chunk, "dana");
  }

  static RequirementOverride done(Saved s) {
    assertThat(s).isInstanceOf(Saved.Done.class);
    return ((Saved.Done) s).override();
  }

  @Test
  void orgNumbersAreNeverReused() {
    String chunk = ready(a, "p");
    assertThat(done(store.add(addition(a, chunk))).requirementId()).isEqualTo("ORG-1");
    var second = done(store.add(addition(a, chunk)));
    assertThat(second.requirementId()).isEqualTo("ORG-2");
    assertThat(store.remove(a, second.id(), "dana")).isTrue();
    assertThat(done(store.add(addition(a, chunk))).requirementId()).isEqualTo("ORG-3");
    // Numbered per organization and checklist.
    assertThat(done(store.add(addition(b, ready(b, "p")))).requirementId()).isEqualTo("ORG-1");
  }

  @Test
  void onlyTheOrganizationsOwnReadyPassageOfThePluginCanBeCited() {
    String own = ready(a, "p");
    String others = ready(b, "p");
    String otherPlugin = ready(a, "q");
    assertThat(store.add(addition(a, others))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.add(addition(a, otherPlugin))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.add(addition(a, "policy:" + doc(own) + "#9"))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.add(addition(a, "permit-rules#section-1"))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.add(addition(a, "policy:not-a-uuid#1"))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.tighten(tightening(a, 6, others), o -> false)).isInstanceOf(Saved.PassageUnusable.class);
    // A document being removed can't be cited any more.
    assertThat(policies.requestRemoval(a, doc(own))).isTrue();
    assertThat(store.add(addition(a, own))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.active(a, "p")).isEmpty();
  }

  @Test
  void oneActiveValuePerCheckUnlessTheOldOneNoLongerApplies() {
    String chunk = ready(a, "p");
    var first = done(store.tighten(tightening(a, 6, chunk), o -> false));
    assertThat(store.tighten(tightening(a, 4, chunk), o -> false)).isInstanceOf(Saved.AlreadyTightened.class);
    var second = done(store.tighten(tightening(a, 4, chunk), o -> o.id().equals(first.id())));
    assertThat(store.active(a, "p")).extracting(RequirementOverride::id).containsExactly(second.id());
    assertThat(store.find(a, first.id())).hasValueSatisfying(o -> {
      assertThat(o.active()).isFalse();
      assertThat(o.removedBy()).isEqualTo(RequirementOverride.SUPERSEDED);
    });
  }

  @Test
  void undoKeepsTheRowAndIsScopedByOrganization() {
    var o = done(store.add(addition(a, ready(a, "p"))));
    assertThat(store.remove(b, o.id(), "eve")).isFalse();
    assertThat(store.find(b, o.id())).isEmpty();
    assertThat(store.remove(a, o.id(), "dana")).isTrue();
    assertThat(store.remove(a, o.id(), "dana")).isFalse();
    assertThat(store.find(a, o.id())).hasValueSatisfying(x -> {
      assertThat(x.removedBy()).isEqualTo("dana");
      assertThat(x.removedAt()).isNotNull();
    });
    assertThat(store.active(a, "p")).isEmpty();
  }

  @Test
  void aCitedPolicyDocumentCantBeRemoved() {
    String chunk = ready(a, "p");
    var o = done(store.add(addition(a, chunk)));
    var refused = policies.requestRemoval(a, doc(chunk), x -> false);
    assertThat(refused).isEqualTo(new PolicyStore.Removal.Cited(List.of(o)));
    assertThat(policies.requestRemoval(a, doc(chunk))).isFalse();
    assertThat(policies.find(a, doc(chunk)).orElseThrow().status()).isEqualTo(PolicyDocument.Status.READY);
    assertThat(store.remove(a, o.id(), "dana")).isTrue();
    assertThat(policies.requestRemoval(a, doc(chunk), x -> false)).isEqualTo(new PolicyStore.Removal.Removed(List.of()));
  }

  @Test
  void aSupersededChangeIsRetiredWhenItsDocumentIsRemoved() {
    String chunk = ready(a, "p");
    var o = done(store.tighten(tightening(a, 6, chunk), x -> false));
    var removed = policies.requestRemoval(a, doc(chunk), x -> x.id().equals(o.id()));
    assertThat(removed).isInstanceOf(PolicyStore.Removal.Removed.class);
    assertThat(((PolicyStore.Removal.Removed) removed).retired()).extracting(RequirementOverride::id)
        .containsExactly(o.id());
    assertThat(store.find(a, o.id()).orElseThrow().removedBy()).isEqualTo(RequirementOverride.SUPERSEDED);
    assertThat(policies.requestRemoval(a, doc(chunk), x -> false)).isInstanceOf(PolicyStore.Removal.NotFound.class);
  }

  @Test
  void atMostTwentyFiveAddedRequirementsPerChecklist() {
    String chunk = ready(a, "p");
    for (int i = 0; i < RequirementStore.MAX_ADDED; i++) {
      done(store.add(addition(a, chunk)));
    }
    assertThat(store.add(addition(a, chunk))).isInstanceOf(Saved.TooMany.class);
  }

  @Test
  void theSnapshotHoldsPoliciesAndActiveChangesOfOneOrganizationAndPlugin() {
    String chunk = ready(a, "p");
    var added = done(store.add(addition(a, chunk)));
    var tightened = done(store.tighten(tightening(a, 6, chunk), x -> false));
    done(store.add(addition(b, ready(b, "p"))));
    var snap = store.snapshot(a, "p");
    assertThat(snap.knowledge().passageIds()).containsExactly(chunk, chunk.replace("#1", "#2"));
    assertThat(snap.requirements().changes()).containsExactly(
        new OrgRequirement.Added(added.id().toString(), "ORG-1", "Our form on file", "form", chunk),
        new OrgRequirement.Tightened(tightened.id().toString(), "R-1", "expiry", "issueDate", "months", "months", 6,
            chunk));
    assertThat(snap.requirements().fits(a, "p")).isTrue();
    assertThat(store.snapshot(a, "q")).isEqualTo(ReviewSnapshot.NONE);
  }
}
