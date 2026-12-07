package org.enrollcheck.core.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.PolicyDocument.Status;
import org.junit.jupiter.api.Test;

/** KL-01, KL-02, DR-12, review findings 1 and 8: org scoping, claims, fencing and tombstones in memory. */
class InMemoryPolicyDataTest {

  static final Instant T = Instant.parse("2026-12-05T10:00:00Z");
  static final Duration STALE = Duration.ofMinutes(6);
  final InMemoryPolicyData data = new InMemoryPolicyData();
  final OrgId a = OrgId.random();
  final OrgId b = OrgId.random();

  PolicyDocument upload(OrgId org, String plugin, Instant at) {
    UUID id = UUID.randomUUID();
    var d = PolicyDocument.queued(id, org, plugin, "rules.md", "knowledge/" + id + "/rules.md", 10, at, "dana");
    data.add(d);
    return d;
  }

  static List<Passage> passages(UUID id, int n) {
    return java.util.stream.IntStream.rangeClosed(1, n)
        .mapToObj(i -> new Passage("policy:" + id + "#" + i, "S" + i, "text " + i, "rules.md")).toList();
  }

  @Test
  void documentsAndPassagesAreScopedByOrganization() {
    var d = upload(a, "p", T);
    var job = data.claim(T, STALE).orElseThrow();
    assertThat(data.recordReady(d.id(), job.token(), passages(d.id(), 2), T)).isTrue();

    assertThat(data.list(a)).extracting(PolicyDocument::id).containsExactly(d.id());
    assertThat(data.list(b)).isEmpty();
    assertThat(data.find(b, d.id())).isEmpty();
    assertThat(data.requestRemoval(b, d.id())).isFalse();
    assertThat(data.readyPassages(a, "p")).hasSize(2);
    assertThat(data.readyPassages(b, "p")).isEmpty();
    assertThat(data.readyPassages(a, "other-plugin")).isEmpty();
    assertThat(data.snapshot(a, "p").passageIds()).containsExactly("policy:" + d.id() + "#1", "policy:" + d.id() + "#2");
    assertThat(data.snapshot(b, "p").isEmpty()).isTrue();
  }

  @Test
  void claimsTakeTheOldestQueuedJobOnceAndCountAttempts() {
    var first = upload(a, "p", T);
    var second = upload(b, "p", T.plusSeconds(1));
    var j1 = data.claim(T, STALE).orElseThrow();
    var j2 = data.claim(T, STALE).orElseThrow();
    assertThat(j1.document().id()).isEqualTo(first.id());
    assertThat(j2.document().id()).isEqualTo(second.id());
    assertThat(j1.token()).isNotEqualTo(j2.token());
    assertThat(j1.document().attempts()).isEqualTo(1);
    assertThat(j1.document().status()).isEqualTo(Status.INDEXING);
    assertThat(data.claim(T, STALE)).isEmpty();
  }

  @Test
  void onlyTheCurrentTokenRecords() {
    var d = upload(a, "p", T);
    var job = data.claim(T, STALE).orElseThrow();
    assertThat(data.recordReady(d.id(), UUID.randomUUID(), passages(d.id(), 1), T)).isFalse();
    assertThat(data.recordFailed(d.id(), UUID.randomUUID(), "x", T)).isFalse();
    assertThat(data.find(a, d.id()).orElseThrow().status()).isEqualTo(Status.INDEXING);
    assertThat(data.recordFailed(d.id(), job.token(), "The file could not be read.", T)).isTrue();
    assertThat(data.find(a, d.id()).orElseThrow()).satisfies(x -> {
      assertThat(x.status()).isEqualTo(Status.FAILED);
      assertThat(x.error()).isEqualTo("The file could not be read.");
    });
    assertThat(data.recordReady(d.id(), job.token(), passages(d.id(), 1), T)).as("already recorded").isFalse();
  }

  @Test
  void removingWinsOverARunningAttemptAndLeavesATombstone() {
    var d = upload(a, "p", T);
    var indexing = data.claim(T, STALE).orElseThrow();
    assertThat(data.requestRemoval(a, d.id())).isTrue();
    assertThat(data.list(a)).as("hidden at once").isEmpty();
    assertThat(data.recordReady(d.id(), indexing.token(), passages(d.id(), 1), T)).isFalse();
    assertThat(data.readyPassages(a, "p")).isEmpty();

    var removal = data.claim(T, STALE).orElseThrow();
    assertThat(removal.kind()).isEqualTo(PolicyJobs.Kind.REMOVE);
    assertThat(data.recordRemoved(d.id(), removal.token(), T)).isTrue();
    assertThat(data.find(a, d.id()).orElseThrow().status()).isEqualTo(Status.REMOVED);
    assertThat(data.requestRemoval(a, d.id())).as("already removed").isFalse();
    assertThat(data.claim(T, STALE)).isEmpty();
  }

  @Test
  void aStaleClaimIsClaimedAgainAndARequeuedJobWaitsForItsTime() {
    var d = upload(a, "p", T);
    var first = data.claim(T, STALE).orElseThrow();
    assertThat(data.claim(T.plus(STALE), STALE)).as("not stale yet").isEmpty();
    var again = data.claim(T.plus(STALE).plusSeconds(1), STALE).orElseThrow();
    assertThat(again.token()).isNotEqualTo(first.token());
    assertThat(again.document().attempts()).isEqualTo(2);
    assertThat(data.recordReady(d.id(), first.token(), passages(d.id(), 1), T)).as("old claim").isFalse();

    Instant later = T.plus(Duration.ofHours(1));
    assertThat(data.requeue(d.id(), again.token(), "The search index was not available.", later)).isTrue();
    assertThat(data.find(a, d.id()).orElseThrow().status()).isEqualTo(Status.QUEUED);
    assertThat(data.claim(later.minusSeconds(1), STALE)).isEmpty();
    assertThat(data.claim(later, STALE).orElseThrow().document().attempts()).isEqualTo(3);
  }
}
