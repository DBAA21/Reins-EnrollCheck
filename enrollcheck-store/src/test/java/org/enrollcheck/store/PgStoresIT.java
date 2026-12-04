package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.enrollcheck.core.store.UserStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DS-01, DR-02, TI-01 on a real PostgreSQL: migrations reach the current schema as the owner, the app connects as its
 * own role, every EnrollCheck table follows the uuid/timestamptz conventions, and the stores scope by organization.
 */
@Tag("integration")
class PgStoresIT {

  /** Same image as docker-compose.yml (enrollcheck-bom property postgres.image). */
  static final String IMAGE = "postgres:17.7";

  static PostgreSQLContainer pg;
  static PgDatabase db;

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer(IMAGE);
    pg.start();
    try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
      c.createStatement().execute("create role enrollcheck_app login password 'app-test-only'");
      c.createStatement().execute("grant usage on schema public to enrollcheck_app");
    }
    db = PgDatabase.start(new PgDatabase.Settings(pg.getJdbcUrl(), "enrollcheck_app", "app-test-only",
        pg.getUsername(), pg.getPassword(), Duration.ofSeconds(5), 4));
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

  private static UserAccount user(OrgId org, String email, Role role) {
    return new UserAccount(UUID.randomUUID(), org, "Name", email, role, "$2a$10$hash", true,
        Instant.parse("2026-12-03T12:00:00Z"), null);
  }

  @Test
  void freshDatabaseReachesCurrentSchema() throws Exception {
    try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
      var rs = c.createStatement().executeQuery(
          "select version from flyway_schema_history where success order by installed_rank");
      List<String> versions = new ArrayList<>();
      while (rs.next()) {
        versions.add(rs.getString(1));
      }
      assertThat(versions).containsExactly("1", "2");
    }
    // Migrating again is a no-op.
    PgDatabase.migrate(new PgDatabase.Settings(pg.getJdbcUrl(), "enrollcheck_app", "app-test-only",
        pg.getUsername(), pg.getPassword(), Duration.ofSeconds(5), 4));
  }

  @Test
  void everyTableHasUuidPkAndTimestamptz() throws Exception {
    try (Connection c = db.dataSource().getConnection()) {
      // DR-02 for EnrollCheck's own tables; Spring Session's schema is the library's own (V2).
      var pks = c.createStatement().executeQuery("""
          select tc.table_name, kcu.column_name, col.data_type
          from information_schema.table_constraints tc
          join information_schema.key_column_usage kcu
            on tc.constraint_name = kcu.constraint_name and tc.table_name = kcu.table_name
          join information_schema.columns col
            on col.table_name = kcu.table_name and col.column_name = kcu.column_name
          where tc.constraint_type = 'PRIMARY KEY' and tc.table_schema = 'public'
            and tc.table_name not like 'spring_session%' and tc.table_name <> 'flyway_schema_history'
          """);
      int tables = 0;
      while (pks.next()) {
        tables++;
        assertThat(pks.getString("column_name")).as(pks.getString("table_name")).isEqualTo("id");
        assertThat(pks.getString("data_type")).as(pks.getString("table_name")).isEqualTo("uuid");
      }
      assertThat(tables).isGreaterThanOrEqualTo(3);
      var times = c.createStatement().executeQuery("""
          select table_name, column_name, data_type from information_schema.columns
          where table_schema = 'public' and (column_name like '%\\_at' escape '\\')
            and table_name not like 'spring_session%' and table_name <> 'flyway_schema_history'
          """);
      while (times.next()) {
        assertThat(times.getString("data_type")).as(times.getString("table_name") + "." + times.getString("column_name"))
            .isEqualTo("timestamp with time zone");
      }
    }
  }

  @Test
  void orgScopingHolds() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var users = new PgUserStore(db.dataSource());
    var a = orgs.create("Org A").orgId();
    var b = orgs.create("Org B").orgId();
    var alice = users.create(user(a, "alice-" + UUID.randomUUID() + "@a.example", Role.ORG_ADMIN));
    users.create(user(b, "bob-" + UUID.randomUUID() + "@b.example", Role.STAFF));

    assertThat(users.list(a)).extracting(UserAccount::userId).containsExactly(alice.userId());
    assertThat(users.find(b, alice.userId())).isEmpty();
    assertThat(users.update(b, alice.withChanges("Renamed", null, false))).isEmpty();
    assertThat(users.find(a, alice.userId()).orElseThrow().name()).isEqualTo("Name");
    assertThat(users.update(a, alice.withChanges("Renamed", Role.STAFF, false))).hasValueSatisfying(u -> {
      assertThat(u.name()).isEqualTo("Renamed");
      assertThat(u.role()).isEqualTo(Role.STAFF);
      assertThat(u.active()).isFalse();
    });

    orgs.setPluginEnabled(a, "library-card", true);
    orgs.setPluginEnabled(a, "library-card", true);
    assertThat(orgs.enabledPlugins(a)).containsExactly("library-card");
    assertThat(orgs.enabledPlugins(b)).isEmpty();
    orgs.setPluginEnabled(a, "library-card", false);
    assertThat(orgs.enabledPlugins(a)).isEmpty();
  }

  @Test
  void anOrganizationAndItsFirstAdminAreOneTransaction() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var users = new PgUserStore(db.dataSource());
    String taken = "taken-" + UUID.randomUUID() + "@example.org";
    users.create(user(orgs.create("Holder " + UUID.randomUUID()).orgId(), taken, Role.STAFF));
    String name = "Atomic " + UUID.randomUUID();

    assertThatThrownBy(() -> orgs.createWithFirstAdmin(name, java.util.Set.of("library-card"),
        id -> user(id, taken, Role.ORG_ADMIN))).isInstanceOf(UserStore.DuplicateEmailException.class);
    assertThat(orgs.all()).as("rolled back").noneMatch(o -> o.name().equals(name));

    String email = "first-" + UUID.randomUUID() + "@example.org";
    var org = orgs.createWithFirstAdmin(name, java.util.Set.of("library-card"), id -> user(id, email, Role.ORG_ADMIN));
    assertThat(users.list(org.orgId())).extracting(UserAccount::email).containsExactly(email);
    assertThat(orgs.enabledPlugins(org.orgId())).containsExactly("library-card");
    assertThatThrownBy(() -> orgs.createWithFirstAdmin(name.toUpperCase(), java.util.Set.of(),
        id -> user(id, "x-" + UUID.randomUUID() + "@example.org", Role.ORG_ADMIN)))
        .isInstanceOf(org.enrollcheck.core.store.OrganizationStore.DuplicateNameException.class);
  }

  @Test
  void emailsAreUniqueWithoutCaseAndPlatformAdminsHaveNoOrg() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var users = new PgUserStore(db.dataSource());
    var org = orgs.create("Org C").orgId();
    String email = "dana-" + UUID.randomUUID() + "@example.org";
    users.create(user(org, email, Role.STAFF));
    assertThat(users.findByEmail(email.toUpperCase())).isPresent();
    assertThatThrownBy(() -> users.create(user(org, email.toUpperCase(), Role.STAFF)))
        .isInstanceOf(UserStore.DuplicateEmailException.class);
    users.create(user(null, "root-" + UUID.randomUUID() + "@example.org", Role.PLATFORM_ADMIN));
    assertThat(users.anyPlatformAdmin()).isTrue();
  }
}
