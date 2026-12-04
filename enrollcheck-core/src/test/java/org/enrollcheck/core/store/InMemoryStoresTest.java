package org.enrollcheck.core.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** DS-03, TI-01: the in-memory stores scope every org-owned call by organization; no database needed. */
class InMemoryStoresTest {

  private final Clock clock = Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC);

  private static UserAccount user(OrgId org, String email, Role role) {
    return new UserAccount(UUID.randomUUID(), org, "Name " + email, email, role, "$2a$10$hash", true,
        Instant.parse("2026-12-03T12:00:00Z"), null);
  }

  @Test
  void everyOrgScopedCallFiltersByOrg() {
    var orgs = new InMemoryOrganizationStore(clock);
    var users = new InMemoryUserStore();
    var a = orgs.create("Org A").orgId();
    var b = orgs.create("Org B").orgId();
    var alice = users.create(user(a, "alice@a.example", Role.ORG_ADMIN));
    users.create(user(b, "bob@b.example", Role.STAFF));

    assertThat(users.list(a)).extracting(UserAccount::email).containsExactly("alice@a.example");
    assertThat(users.find(b, alice.userId())).as("org B can't see org A's user").isEmpty();
    assertThat(users.update(b, alice.withChanges("Renamed", null, false))).isEmpty();
    assertThat(users.find(a, alice.userId())).hasValueSatisfying(u -> assertThat(u.active()).isTrue());

    orgs.setPluginEnabled(a, "library-card", true);
    assertThat(orgs.enabledPlugins(a)).containsExactly("library-card");
    assertThat(orgs.enabledPlugins(b)).isEmpty();
  }

  @Test
  void emailsAreUniqueWithoutCase() {
    var users = new InMemoryUserStore();
    var org = OrgId.random();
    users.create(user(org, "Dana@Example.org", Role.STAFF));
    assertThat(users.findByEmail(" dana@example.ORG ")).isPresent();
    assertThatThrownBy(() -> users.create(user(OrgId.random(), "dana@example.org", Role.STAFF)))
        .isInstanceOf(UserStore.DuplicateEmailException.class);
  }

  @Test
  void aPlatformAdminHasNoOrganizationAndEveryoneElseHasOne() {
    assertThatThrownBy(() -> user(null, "x@example.org", Role.STAFF)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> user(OrgId.random(), "x@example.org", Role.PLATFORM_ADMIN))
        .isInstanceOf(IllegalArgumentException.class);
    var users = new InMemoryUserStore();
    assertThat(users.anyPlatformAdmin()).isFalse();
    users.create(user(null, "root@example.org", Role.PLATFORM_ADMIN));
    assertThat(users.anyPlatformAdmin()).isTrue();
  }

  @Test
  void anOrganizationAndItsFirstAdminAreCreatedTogetherOrNotAtAll() {
    var users = new InMemoryUserStore();
    var orgs = new InMemoryOrganizationStore(clock, users);
    users.create(user(OrgId.random(), "taken@example.org", Role.STAFF));

    assertThatThrownBy(() -> orgs.createWithFirstAdmin("New org", java.util.Set.of("p"),
        id -> user(id, "taken@example.org", Role.ORG_ADMIN))).isInstanceOf(UserStore.DuplicateEmailException.class);
    assertThat(orgs.all()).as("no organization left without an admin").isEmpty();

    var org = orgs.createWithFirstAdmin("New org", java.util.Set.of("p"),
        id -> user(id, "first@example.org", Role.ORG_ADMIN));
    assertThat(users.list(org.orgId())).extracting(UserAccount::email).containsExactly("first@example.org");
    assertThat(orgs.enabledPlugins(org.orgId())).containsExactly("p");
    assertThatThrownBy(() -> orgs.createWithFirstAdmin("NEW ORG", java.util.Set.of(),
        id -> user(id, "other@example.org", Role.ORG_ADMIN)))
        .isInstanceOf(OrganizationStore.DuplicateNameException.class);
    assertThatThrownBy(() -> orgs.create("new org")).isInstanceOf(OrganizationStore.DuplicateNameException.class);
  }

  @Test
  void signInIsRecorded() {
    var users = new InMemoryUserStore();
    var u = users.create(user(OrgId.random(), "s@example.org", Role.STAFF));
    users.recordSignIn(u.userId(), Instant.parse("2026-12-03T13:00:00Z"));
    assertThat(users.findById(u.userId()).orElseThrow().lastSignInAt()).isEqualTo("2026-12-03T13:00:00Z");
  }
}
