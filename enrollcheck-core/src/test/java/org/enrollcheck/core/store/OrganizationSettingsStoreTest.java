package org.enrollcheck.core.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * M5 Settings screen, DR-17 (line S): an organization's settings are stored with it, saved together with its name, and a
 * name another organization uses changes nothing. PgOrganizationSettingsIT checks the same on PostgreSQL.
 */
class OrganizationSettingsStoreTest {

  private final Clock clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC);
  private static final Instant SAVED = Instant.parse("2026-12-07T13:00:00Z");

  @Test
  void anOrganizationWithoutSettingsHasNoneAndAnUnknownOneIsEmpty() {
    var orgs = new InMemoryOrganizationStore(clock);
    var a = orgs.create("Org A").orgId();
    assertThat(orgs.settings(a)).contains(OrganizationSettings.NONE);
    assertThat(orgs.settings(OrgId.random())).isEmpty();
    assertThat(orgs.saveSettings(OrgId.random(), "Nobody", OrganizationSettings.NONE)).isFalse();
  }

  @Test
  void aNewOrganizationKeepsTheZoneItWasCreatedWith() {
    var users = new InMemoryUserStore();
    var orgs = new InMemoryOrganizationStore(clock, users);
    var a = orgs.create("Org A", "America/New_York").orgId();
    var b = orgs.createWithFirstAdmin("Org B", Set.of(), "America/Los_Angeles",
        id -> new UserAccount(UUID.randomUUID(), id, "Bea", "bea@b.example", Role.ORG_ADMIN, "x", true,
            clock.instant(), null)).orgId();
    assertThat(orgs.settings(a).orElseThrow().timeZone()).isEqualTo("America/New_York");
    assertThat(orgs.settings(b).orElseThrow().timeZone()).isEqualTo("America/Los_Angeles");
  }

  @Test
  void savingRenamesAndStoresTheSettingsTogetherForThatOrganizationOnly() {
    var orgs = new InMemoryOrganizationStore(clock);
    var a = orgs.create("Org A", "UTC").orgId();
    var b = orgs.create("Org B", "UTC").orgId();
    UUID by = UUID.randomUUID();
    var saved = new OrganizationSettings("Front desk", "Jordan Lee", "jordan@a.example", "America/Chicago", SAVED, by);

    assertThat(orgs.saveSettings(a, "Org A renamed", saved)).isTrue();

    assertThat(orgs.find(a).orElseThrow().name()).isEqualTo("Org A renamed");
    assertThat(orgs.find(a).orElseThrow().createdAt()).isEqualTo(clock.instant());
    assertThat(orgs.settings(a)).contains(saved);
    assertThat(orgs.find(b).orElseThrow().name()).isEqualTo("Org B");
    assertThat(orgs.settings(b).orElseThrow().timeZone()).isEqualTo("UTC");
  }

  @Test
  void anotherOrganizationsNameChangesNothingButOnlyChangingTheCaseOfOnesOwnIsAllowed() {
    var orgs = new InMemoryOrganizationStore(clock);
    var a = orgs.create("Org A", "UTC").orgId();
    orgs.create("Org B", "UTC");
    var next = new OrganizationSettings("Desk", null, null, "America/Denver", SAVED, UUID.randomUUID());

    assertThatThrownBy(() -> orgs.saveSettings(a, "org b", next))
        .isInstanceOf(OrganizationStore.DuplicateNameException.class);
    assertThat(orgs.find(a).orElseThrow().name()).isEqualTo("Org A");
    assertThat(orgs.settings(a).orElseThrow().timeZone()).as("the settings did not change either").isEqualTo("UTC");

    assertThat(orgs.saveSettings(a, "ORG A", next)).isTrue();
    assertThat(orgs.find(a).orElseThrow().name()).isEqualTo("ORG A");
  }
}
