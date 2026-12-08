package org.enrollcheck.core.offboarding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.store.InMemoryModelConnectionStore;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.InMemoryPolicyData;
import org.enrollcheck.core.store.InMemoryRequirementData;
import org.enrollcheck.core.store.InMemorySignInAttemptStore;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PacketRow;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.Test;

/** DR-16, in-memory parity: the same guard, idempotence and fencing as PostgreSQL, and the other organization stays. */
class InMemoryOffboardingStoreTest {

  static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

  final InMemoryUserStore users = new InMemoryUserStore();
  final InMemoryOrganizationStore orgs = new InMemoryOrganizationStore(Clock.systemUTC(), users);
  final InMemoryPacketData packets = new InMemoryPacketData();
  final InMemoryPolicyData policies = new InMemoryPolicyData();
  final InMemoryRequirementData requirements = new InMemoryRequirementData(policies);
  final InMemoryApprovalStore approvals = new InMemoryApprovalStore(packets);
  final InMemoryModelConnectionStore models = new InMemoryModelConnectionStore();
  final InMemorySignInAttemptStore attempts = new InMemorySignInAttemptStore();
  final InMemoryOffboardingStore store = new InMemoryOffboardingStore(orgs, users, packets, policies, requirements,
      approvals, models, attempts);

  OrgId org(String name) {
    var o = orgs.createWithFirstAdmin(name, Set.of("p"), null, id -> new UserAccount(UUID.randomUUID(), id, "n",
        name.toLowerCase().replace(' ', '-') + "@example.org", Role.ORG_ADMIN, "h", true, NOW, null)).orgId();
    packets.save(new PacketRow(o, UUID.randomUUID(), "p", "DONE", NOW, "{}"));
    policies.add(PolicyDocument.queued(UUID.randomUUID(), o, "p", "x.md", "k", 1, NOW, "n"));
    attempts.start("key-" + o, "ip", NOW, NOW.minusSeconds(60));
    return o;
  }

  @Test
  void deletesOnlyADeletingOrganizationOnceAndLeavesTheOther() {
    OrgId a = org("Org A");
    OrgId b = org("Org B");
    assertThatThrownBy(() -> store.deleteOrganizationData(a, List.of())).hasMessageContaining("not being deleted");
    assertThat(store.leftovers(a)).containsKeys("organizations", "users", "packets", "policy_documents");

    var job = store.request(a, UUID.randomUUID(), NOW);
    assertThat(orgs.active(a)).isFalse();
    assertThat(orgs.active(b)).isTrue();
    assertThatThrownBy(() -> store.request(a, UUID.randomUUID(), NOW))
        .isInstanceOf(OffboardingStore.NotActiveException.class);
    assertThat(store.accountEmails(a)).containsExactly("org-a@example.org");

    Map<String, Long> counts = store.deleteOrganizationData(a, List.of("key-" + a));
    assertThat(counts).containsEntry("packets", 1L).containsEntry("users", 1L).containsEntry("organizations", 1L)
        .containsEntry("sign_in_attempts", 1L).containsEntry("policy_documents", 1L);
    assertThat(store.leftovers(a)).isEmpty();
    assertThat(store.deleteOrganizationData(a, List.of("key-" + a))).as("idempotent").isEmpty();
    assertThat(store.job(job.jobId()).orElseThrow().counts()).containsEntry("packets", 1L);

    assertThat(store.leftovers(b)).containsKeys("organizations", "users", "packets", "policy_documents");
    assertThat(attempts.all()).extracting(InMemorySignInAttemptStore.Attempt::accountKey).containsExactly("key-" + b);
  }

  @Test
  void theJobIsFencedAndRetriable() {
    OrgId a = org("Org C");
    var job = store.request(a, UUID.randomUUID(), NOW);
    var claimed = store.claim(NOW, Duration.ofMinutes(1)).orElseThrow();
    assertThat(store.claim(NOW, Duration.ofMinutes(1))).as("held").isEmpty();
    assertThat(store.advance(job.jobId(), UUID.randomUUID(), OffboardingJob.Step.GRAPH, Map.of(), NOW)).isFalse();
    assertThat(store.advance(job.jobId(), claimed.token(), OffboardingJob.Step.GRAPH, Map.of(), NOW)).isTrue();
    assertThat(store.requeue(job.jobId(), claimed.token(), "e", NOW.plusSeconds(10), NOW)).isTrue();
    assertThat(store.claim(NOW.plusSeconds(5), Duration.ofMinutes(1))).as("not before").isEmpty();
    var again = store.claim(NOW.plusSeconds(10), Duration.ofMinutes(1)).orElseThrow();
    assertThat(again.step()).isEqualTo(OffboardingJob.Step.GRAPH);
    assertThat(again.attempts()).isEqualTo(1);
    var stale = store.claim(NOW.plus(Duration.ofMinutes(5)), Duration.ofMinutes(1)).orElseThrow();
    assertThat(store.fail(job.jobId(), again.token(), "x", NOW)).isFalse();
    assertThat(store.fail(job.jobId(), stale.token(), "x", NOW)).isTrue();
    assertThat(store.retry(job.jobId(), NOW)).isTrue();
    assertThat(store.job(job.jobId()).orElseThrow().state()).isEqualTo(OffboardingJob.State.QUEUED);
  }
}
