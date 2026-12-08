package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * M5 Settings screen and DR-17 (line S) on a real PostgreSQL (V10): settings are stored per organization, a new
 * organization keeps the zone it was created with, a rename and its settings are one UPDATE, and a name another
 * organization uses changes nothing. PgStoresIT's convention tests cover the new columns (timestamptz, uuid).
 */
@Tag("integration")
class PgOrganizationSettingsIT {

  static PostgreSQLContainer pg;
  static PgDatabase db;
  static PgOrganizationStore orgs;

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer(PgStoresIT.IMAGE);
    pg.start();
    try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
      c.createStatement().execute("create role enrollcheck_app login password 'app-test-only'");
      c.createStatement().execute("grant usage on schema public to enrollcheck_app");
    }
    db = PgDatabase.start(new PgDatabase.Settings(pg.getJdbcUrl(), "enrollcheck_app", "app-test-only",
        pg.getUsername(), pg.getPassword(), Duration.ofSeconds(5), 4));
    orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
  }

  @AfterAll
  static void stop() {
    if (db != null) {
      db.close();
    }
    if (pg != null) {
      pg.stop();
    }
  }

  private static String unique(String name) {
    return name + " " + UUID.randomUUID();
  }

  @Test
  void organizationSettingsAreStoredPerOrganization() {
    var a = orgs.create(unique("Settings A"), "America/New_York").orgId();
    var b = orgs.create(unique("Settings B"), "America/Los_Angeles").orgId();
    var c = orgs.createWithFirstAdmin(unique("Settings C"), Set.of(), "Pacific/Kiritimati",
        id -> new UserAccount(UUID.randomUUID(), id, "Cy", "cy-" + UUID.randomUUID() + "@c.example", Role.ORG_ADMIN,
            "$2a$10$hash", true, Instant.parse("2026-12-07T12:00:00Z"), null)).orgId();
    assertThat(orgs.settings(a)).contains(OrganizationSettings.zoneOnly("America/New_York"));
    assertThat(orgs.settings(c).orElseThrow().timeZone()).isEqualTo("Pacific/Kiritimati");
    assertThat(orgs.settings(OrgId.random())).isEmpty();
    assertThat(orgs.settings(orgs.create(unique("No zone")).orgId())).contains(OrganizationSettings.NONE);

    UUID by = UUID.randomUUID();
    String renamed = unique("Settings A renamed");
    var saved = new OrganizationSettings("Front desk", "Jordan Lee", "jordan@a.example", "America/Chicago",
        Instant.parse("2026-12-07T13:00:00Z"), by);
    assertThat(orgs.saveSettings(a, renamed, saved)).isTrue();

    assertThat(orgs.settings(a)).contains(saved);
    assertThat(orgs.find(a).orElseThrow().name()).isEqualTo(renamed);
    assertThat(orgs.settings(b)).as("B unchanged").contains(OrganizationSettings.zoneOnly("America/Los_Angeles"));
    assertThat(orgs.saveSettings(OrgId.random(), unique("Nobody"), saved)).isFalse();
  }

  @Test
  void renameToAnotherOrganizationsNameChangesNothing() {
    String taken = unique("Taken");
    orgs.create(taken, "UTC");
    String own = unique("Own");
    var a = orgs.create(own, "UTC").orgId();
    var next = new OrganizationSettings("Desk", null, null, "America/Denver", Instant.parse("2026-12-07T13:00:00Z"),
        UUID.randomUUID());

    assertThatThrownBy(() -> orgs.saveSettings(a, taken.toUpperCase(), next))
        .isInstanceOf(OrganizationStore.DuplicateNameException.class);
    assertThat(orgs.find(a).orElseThrow().name()).isEqualTo(own);
    assertThat(orgs.settings(a)).as("nothing half-saved").contains(OrganizationSettings.zoneOnly("UTC"));

    // Only the case of its own name: allowed.
    assertThat(orgs.saveSettings(a, own.toUpperCase(), next)).isTrue();
    assertThat(orgs.find(a).orElseThrow().name()).isEqualTo(own.toUpperCase());
  }
}
