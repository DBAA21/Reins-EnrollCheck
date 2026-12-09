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

  /** Versions of the module's {@code V<n>__*.sql} migration sources, numerically sorted (run from the module dir). */
  private static List<String> migrationFileVersions() throws Exception {
    var folder = java.nio.file.Path.of("src/main/resources/db/migration");
    assertThat(folder).as("migration sources, relative to the module directory").isDirectory();
    try (var files = java.nio.file.Files.list(folder)) {
      return files.map(f -> f.getFileName().toString())
          .filter(n -> n.matches("V\\d+__.+\\.sql"))
          .map(n -> n.substring(1, n.indexOf("__")))
          .sorted(java.util.Comparator.comparingInt(Integer::parseInt))
          .toList();
    }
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
      // Exactly the migrations the module ships, in version order: a missing, extra or failed one fails the test,
      // and a new migration needs no edit here (DECISIONS "Parallel work after M1": numbers come at rebase).
      assertThat(versions).isNotEmpty().containsExactlyElementsOf(migrationFileVersions());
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

  @Test
  void packetDataIsScopedByOrganization() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var data = new PgPacketData(db.dataSource());
    var a = orgs.create("Packets A " + UUID.randomUUID()).orgId();
    var b = orgs.create("Packets B " + UUID.randomUUID()).orgId();
    UUID p = UUID.randomUUID();
    Instant t = Instant.parse("2026-12-03T12:00:00Z");
    data.save(new org.enrollcheck.core.store.PacketRow(a, p, "library-card", "REVIEWING", t, "{\"x\":1}"));
    data.save(new org.enrollcheck.core.store.PacketRow(a, p, "library-card", "DONE", t, "{\"x\":2}"));
    // A row with the same id from another organization never overwrites it, and says so.
    assertThatThrownBy(() -> data.save(new org.enrollcheck.core.store.PacketRow(b, p, "library-card", "FAILED", t,
        "{\"x\":3}"))).isInstanceOf(IllegalStateException.class);

    assertThat(data.find(a, p)).hasValueSatisfying(r -> {
      assertThat(r.status()).isEqualTo("DONE");
      assertThat(r.data()).contains("2");
    });
    assertThat(data.find(b, p)).isEmpty();
    assertThat(data.packets(b)).isEmpty();
    assertThat(data.withStatus(java.util.List.of("DONE"))).anyMatch(r -> r.packetId().equals(p));

    String session = UUID.randomUUID().toString();
    var report = new org.enrollcheck.core.model.ReviewReport(session, p.toString(), "library-card",
        org.enrollcheck.core.model.SessionStatus.COMPLETED, null, "m", t, t.plusSeconds(5), java.util.List.of(),
        java.util.List.of(), java.util.Map.of("findings", 0), null, "audit:" + session);
    data.saveReport(a, p, report);
    assertThat(data.report(a, p)).hasValueSatisfying(r -> assertThat(r.sessionId()).isEqualTo(session));
    assertThat(data.report(b, p)).isEmpty();

    data.addMark(a, p, new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f1", "dana", t, "wrong"));
    assertThat(data.marks(a, p)).singleElement().satisfies(m -> assertThat(m.reason()).isEqualTo("wrong"));
    assertThat(data.marks(b, p)).isEmpty();
    // V4: one mark per finding and kind, even across server instances.
    assertThatThrownBy(() -> data.addMark(a, p,
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f1", "alex", t, "again")))
        .isInstanceOf(IllegalStateException.class);
    data.addMark(a, p, new org.enrollcheck.core.store.ReviewStore.Mark("REVIEWED", "f1", "alex", t, null));
    // A merged issue row: its marks go in all or none (one transaction).
    assertThatThrownBy(() -> data.addMarks(a, p, java.util.List.of(
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f3", "sam", t, "x"),
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f1", "sam", t, "x"))))
        .isInstanceOf(IllegalStateException.class);
    assertThat(data.marks(a, p)).noneMatch(m -> m.findingId().equals("f3"));
    assertThatThrownBy(() -> data.addMarks(a, p, java.util.List.of(
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f3", "sam", t, "x"),
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f3", "sam", t, "x"))))
        .isInstanceOf(IllegalStateException.class);
    assertThat(data.marks(a, p)).noneMatch(m -> m.findingId().equals("f3"));
    data.addMarks(a, p, java.util.List.of(
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f3", "sam", t, "x"),
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f4", "sam", t, "x")));
    assertThat(data.marks(a, p)).filteredOn(m -> m.kind().equals("DISMISSED"))
        .extracting(org.enrollcheck.core.store.ReviewStore.Mark::findingId).containsExactlyInAnyOrder("f1", "f3", "f4");
    assertThat(data.marks(b, p)).isEmpty();

    // V4: a row of organization B can't point at A's packet (TI-01, in the schema too).
    String other = UUID.randomUUID().toString();
    var foreign = new org.enrollcheck.core.model.ReviewReport(other, p.toString(), "library-card",
        org.enrollcheck.core.model.SessionStatus.COMPLETED, null, "m", t, t.plusSeconds(5), java.util.List.of(),
        java.util.List.of(), java.util.Map.of("findings", 0), null, "audit:" + other);
    assertThatThrownBy(() -> data.saveReport(b, p, foreign))
        .isInstanceOf(org.enrollcheck.core.store.StoreUnavailableException.class);
    assertThatThrownBy(() -> data.addMark(b, p,
        new org.enrollcheck.core.store.ReviewStore.Mark("DISMISSED", "f2", "ben", t, "x")))
        .isInstanceOf(org.enrollcheck.core.store.StoreUnavailableException.class);
    assertThat(data.report(b, p)).isEmpty();
  }

  @Test
  void theAuditLogIsInsertOnlyForTheAppRole() throws Exception {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var data = new PgPacketData(db.dataSource());
    var a = orgs.create("Audit " + UUID.randomUUID()).orgId();
    String session = UUID.randomUUID().toString();
    Instant t = Instant.parse("2026-12-03T12:00:00Z");
    data.append(a, new org.enrollcheck.core.model.TrajectoryEvent(session, 1, t, "session",
        org.enrollcheck.core.model.EventType.SESSION_STARTED, java.util.Map.of("k", "v"), null, null, null));
    data.append(a, new org.enrollcheck.core.model.TrajectoryEvent(session, 2, t, "reviewer",
        org.enrollcheck.core.model.EventType.LLM_REQUEST, java.util.Map.of(), 12L, 100L, 50L));
    var mark = data.appendNext(a, session, "web", org.enrollcheck.core.model.EventType.FINDING_DISMISSED,
        java.util.Map.of("user", "dana"), t);
    assertThat(mark.seq()).isEqualTo(3);
    var events = data.events(a, session);
    assertThat(events).extracting(org.enrollcheck.core.model.TrajectoryEvent::seq).containsExactly(1L, 2L, 3L);
    assertThat(events.get(1).inputTokens()).isEqualTo(100L);
    assertThat(events.get(0).payload()).containsEntry("k", "v");
    assertThat(data.events(org.enrollcheck.core.store.OrgId.random(), session)).isEmpty();

    // DS-02: the app's role can't change or remove an audit event.
    try (Connection c = db.dataSource().getConnection()) {
      assertThatThrownBy(() -> c.createStatement().executeUpdate("update audit_events set actor = 'x'"))
          .isInstanceOf(java.sql.SQLException.class).hasMessageContaining("permission denied");
      assertThatThrownBy(() -> c.createStatement().executeUpdate("delete from audit_events"))
          .isInstanceOf(java.sql.SQLException.class).hasMessageContaining("permission denied");
    }
  }

  // ---- usage (V9, DR-15)

  @Test
  void usageIsCountedPerOrganizationAndUtcMonth() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var data = new PgPacketData(db.dataSource());
    var usage = new PgUsageStore(db.dataSource());
    var a = orgs.create("Usage A " + UUID.randomUUID()).orgId();
    var b = orgs.create("Usage B " + UUID.randomUUID()).orgId();
    String s1 = UUID.randomUUID().toString();
    // 23:30 on Nov 30 in UTC is November, whatever the server's zone.
    Instant nov = Instant.parse("2031-11-30T23:30:00Z");
    Instant dec = Instant.parse("2031-12-01T00:30:00Z");
    data.append(a, new org.enrollcheck.core.model.TrajectoryEvent(s1, 1, nov, "session",
        org.enrollcheck.core.model.EventType.SESSION_STARTED, java.util.Map.of(), null, null, null));
    data.append(a, new org.enrollcheck.core.model.TrajectoryEvent(s1, 2, nov, "reviewer",
        org.enrollcheck.core.model.EventType.LLM_RESPONSE, java.util.Map.of(), 10L, 100L, 20L));
    data.append(a, new org.enrollcheck.core.model.TrajectoryEvent(s1, 3, dec, "judge",
        org.enrollcheck.core.model.EventType.LLM_RESPONSE, java.util.Map.of(), 10L, 7L, 3L));
    data.append(a, new org.enrollcheck.core.model.TrajectoryEvent(s1, 4, dec, "session",
        org.enrollcheck.core.model.EventType.SESSION_COMPLETED, java.util.Map.of(), null, null, null));

    var months = usage.monthly(a, java.time.YearMonth.of(2031, 10), java.time.YearMonth.of(2031, 12));
    assertThat(months).containsExactly(
        new org.enrollcheck.core.store.UsageStore.MonthUsage(java.time.YearMonth.of(2031, 11), 1, 1, 100, 20),
        new org.enrollcheck.core.store.UsageStore.MonthUsage(java.time.YearMonth.of(2031, 12), 0, 1, 7, 3));
    assertThat(usage.monthly(b, java.time.YearMonth.of(2031, 10), java.time.YearMonth.of(2031, 12))).isEmpty();
    var byOrg = usage.byOrganization(java.time.YearMonth.of(2031, 11));
    assertThat(byOrg).containsKey(a).doesNotContainKey(b);
  }

  // ---- sign-in attempts (V8, DR-14)

  @Test
  void signInAttemptsCountFailuresResetOnSuccessAndArePurged() {
    var store = new PgSignInAttemptStore(db.dataSource());
    String account = "a" + UUID.randomUUID();
    String ip = "i" + UUID.randomUUID();
    Instant t = Instant.parse("2026-12-06T10:00:00Z");
    var failed = org.enrollcheck.core.store.SignInAttemptStore.Outcome.FAILED;
    for (int i = 0; i < 3; i++) {
      store.finish(store.start(account, ip, t.plusSeconds(i), t.minusSeconds(86_400)), failed);
    }
    UUID pending = store.start(account, ip, t.plusSeconds(10), t.minusSeconds(86_400));
    UUID self = store.start(account, ip, t.plusSeconds(11), t.minusSeconds(86_400));
    var c = store.counts(account, ip, t.minusSeconds(1), self);
    // Three failures and one attempt still in flight count; the asking attempt itself does not.
    assertThat(c.accountFailures()).isEqualTo(4);
    assertThat(c.ipFailures()).isEqualTo(4);
    assertThat(c.accountNewest()).isEqualTo(t.plusSeconds(10));
    // Outside the window nothing counts.
    assertThat(store.counts(account, ip, t.plusSeconds(60), self).accountFailures()).isZero();

    // A success clears the account's failures; the address keeps counting them.
    store.finish(pending, failed);
    store.finish(self, org.enrollcheck.core.store.SignInAttemptStore.Outcome.SUCCEEDED);
    UUID next = store.start(account, ip, t.plusSeconds(20), t.minusSeconds(86_400));
    var after = store.counts(account, ip, t.minusSeconds(1), next);
    assertThat(after.accountFailures()).isZero();
    assertThat(after.ipFailures()).isEqualTo(4);

    // An insert a day later removes everything older than its purge time.
    UUID later = store.start(account, ip, t.plusSeconds(90_000), t.plusSeconds(90_000 - 86_400));
    assertThat(store.counts(account, ip, t.minusSeconds(1), later).ipFailures()).isZero();
  }

  // ---- approval requests (V5, DR-11)

  private record Seeded(OrgId org, UUID packet, String session) {}

  private Seeded packetOf(String name) {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var data = new PgPacketData(db.dataSource());
    var org = orgs.create(name + " " + UUID.randomUUID()).orgId();
    UUID packet = UUID.randomUUID();
    data.save(new org.enrollcheck.core.store.PacketRow(org, packet, "library-card", "REVIEWING",
        Instant.parse("2026-12-05T10:00:00Z"), "{}"));
    return new Seeded(org, packet, UUID.randomUUID().toString());
  }

  private static org.enrollcheck.core.approval.PendingApproval request(Seeded s) {
    var action = new org.enrollcheck.core.model.Action(UUID.randomUUID().toString(), "reminder_email", "applicant",
        "Hello", List.of("f1"), org.enrollcheck.core.model.ActionStatus.PROPOSED, null);
    return org.enrollcheck.core.approval.PendingApproval.open(s.org(), s.session(), s.packet().toString(),
        "library-card", action, Instant.parse("2026-12-05T10:00:00Z"),
        org.enrollcheck.core.approval.ApprovalTiming.DEFAULT);
  }

  private static org.enrollcheck.core.approval.ApprovalStore.AuditEntry decidedEvent(
      org.enrollcheck.core.approval.PendingApproval r) {
    return new org.enrollcheck.core.approval.ApprovalStore.AuditEntry("approval",
        org.enrollcheck.core.model.EventType.APPROVAL_DECIDED,
        java.util.Map.of("actionId", r.actionId(), "outcome", "APPROVED", "decidedBy", "dana"),
        Instant.parse("2026-12-05T10:01:00Z"));
  }

  @Test
  void approvalRequestsAreStoredPerOrganizationAndReloadable() {
    var store = new PgApprovalStore(db.dataSource());
    Seeded a = packetOf("Approvals A");
    Seeded b = packetOf("Approvals B");
    var r1 = request(a);
    var r2 = request(a);
    store.insert(List.of(r1, r2));
    store.insert(List.of(r1));   // a retried insert of the same session's rows changes nothing

    assertThat(store.find(a.org(), r1.actionId())).contains(r1);
    assertThat(store.find(b.org(), r1.actionId())).isEmpty();
    assertThat(store.find(a.org(), "not-a-uuid")).isEmpty();
    assertThat(store.forPacket(a.org(), a.packet().toString())).containsExactlyInAnyOrder(r1, r2);
    assertThat(store.forPacket(b.org(), a.packet().toString())).isEmpty();
    assertThat(store.forOrganization(b.org())).isEmpty();
    assertThat(store.unfinished()).contains(r1, r2);

    // Another session can't claim an action id; the whole batch is refused.
    var r3 = request(a);
    var thief = new org.enrollcheck.core.approval.PendingApproval(a.org(), r1.actionId(), UUID.randomUUID().toString(),
        r1.packetId(), r1.pluginId(), r1.action(), r1.state(), r1.createdAt(), 0, r1.nextDueAt(), null, null, null,
        null, 0, null, 0);
    assertThatThrownBy(() -> store.insert(List.of(r3, thief))).isInstanceOf(IllegalStateException.class);
    assertThat(store.find(a.org(), r3.actionId())).as("all or none").isEmpty();
    // A request must point at a packet of its own organization (TI-01).
    var foreign = request(new Seeded(b.org(), a.packet(), a.session()));
    assertThatThrownBy(() -> store.insert(List.of(foreign))).isInstanceOf(RuntimeException.class);
  }

  /** Owner decision Q1: the row change and its audit event are one transaction; a stale version writes nothing. */
  @Test
  void aTransitionWritesTheRowAndItsAuditEventTogether() throws Exception {
    var store = new PgApprovalStore(db.dataSource());
    var data = new PgPacketData(db.dataSource());
    Seeded s = packetOf("Transition");
    var r = request(s);
    store.insert(List.of(r));
    data.appendNext(s.org(), s.session(), "session", org.enrollcheck.core.model.EventType.SESSION_STARTED,
        java.util.Map.of(), Instant.parse("2026-12-05T10:00:00Z"));

    var next = r.decided(org.enrollcheck.core.approval.Decision.approved("dana").byUser("u-1"),
        Instant.parse("2026-12-05T10:01:00Z"));
    var stored = store.transition(r, next, decidedEvent(r)).orElseThrow();
    assertThat(stored.state()).isEqualTo(org.enrollcheck.core.approval.PendingApproval.State.APPROVED);
    assertThat(stored.version()).isEqualTo(1);
    assertThat(store.find(s.org(), r.actionId())).contains(stored);
    assertThat(data.events(s.org(), s.session())).extracting(e -> e.eventType().name())
        .containsExactly("SESSION_STARTED", "APPROVAL_DECIDED");

    // The same transition again (a retry after a commit whose answer was lost) finds its own write: no second event.
    assertThat(store.transition(r, next, decidedEvent(r))).contains(stored);
    // A different change from the old version is refused and writes nothing.
    var rejected = r.decided(org.enrollcheck.core.approval.Decision.rejected("sam", "no"), Instant.now());
    assertThat(store.transition(r, rejected, decidedEvent(r))).isEmpty();
    assertThat(data.events(s.org(), s.session())).hasSize(2);
    // Another organization can't move the row.
    var asOther = new org.enrollcheck.core.approval.PendingApproval(OrgId.random(), stored.actionId(),
        stored.sessionId(), stored.packetId(), stored.pluginId(), stored.action(), stored.state(), stored.createdAt(),
        0, stored.nextDueAt(), null, null, null, null, 0, null, stored.version());
    assertThat(store.transition(asOther, asOther.failed("x"), null)).isEmpty();
  }

  @Test
  void whenTheRowUpdateFailsTheAuditEventIsRolledBack() throws Exception {
    var store = new PgApprovalStore(db.dataSource());
    var data = new PgPacketData(db.dataSource());
    Seeded s = packetOf("Rollback");
    var r = request(s);
    store.insert(List.of(r));
    try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
      c.createStatement().execute("""
          create or replace function test_refuse_boom() returns trigger language plpgsql as $$
          begin if new.reason = 'boom' then raise exception 'test: refused'; end if; return new; end $$""");
      c.createStatement().execute("create trigger test_refuse_boom before update on approval_requests "
          + "for each row execute function test_refuse_boom()");
    }
    try {
      assertThatThrownBy(() -> store.transition(r, r.failed("boom"), decidedEvent(r)))
          .isInstanceOf(org.enrollcheck.core.store.StoreUnavailableException.class);
      assertThat(data.events(s.org(), s.session())).isEmpty();
      assertThat(store.find(s.org(), r.actionId())).contains(r);
    } finally {
      try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
        c.createStatement().execute("drop trigger test_refuse_boom on approval_requests");
      }
    }
  }

  /** DS-02 spirit: requests end WITHDRAWN, never deleted; the app role can't delete them. */
  @Test
  void theAppRoleCantDeleteApprovalRequests() throws Exception {
    try (Connection c = db.dataSource().getConnection()) {
      assertThatThrownBy(() -> c.createStatement().executeUpdate("delete from approval_requests"))
          .isInstanceOf(java.sql.SQLException.class).hasMessageContaining("permission denied");
    }
  }

  /** Review finding 3: an action's outbox entry is found by its organization only, so a re-run can reuse it. */
  @Test
  void anOutboxEntryIsFoundByItsOrganizationAndActionId() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var data = new PgPacketData(db.dataSource());
    var a = orgs.create("Outbox find " + UUID.randomUUID()).orgId();
    var executor = new org.enrollcheck.core.store.OutboxStoreExecutor(data, Clock.systemUTC());
    var action = new org.enrollcheck.core.model.Action(UUID.randomUUID().toString(), "reminder_email", "applicant",
        "Hello", java.util.List.of("f1"), org.enrollcheck.core.model.ActionStatus.APPROVED, "dana");
    assertThat(executor.existing(a, action.actionId())).isEmpty();
    String ref = executor.execute(a, UUID.randomUUID().toString(), "p", action);

    assertThat(data.find(a, action.actionId())).hasValueSatisfying(m -> assertThat(m.reference()).isEqualTo(ref));
    assertThat(executor.existing(a, action.actionId())).contains(ref);
    assertThat(data.find(org.enrollcheck.core.store.OrgId.random(), action.actionId())).isEmpty();
    assertThat(data.find(a, UUID.randomUUID().toString())).isEmpty();
  }

  @Test
  void theOutboxIsPerOrganizationAndAnActionRunsOnce() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var data = new PgPacketData(db.dataSource());
    var a = orgs.create("Outbox " + UUID.randomUUID()).orgId();
    var executor = new org.enrollcheck.core.store.OutboxStoreExecutor(data, Clock.systemUTC());
    var action = new org.enrollcheck.core.model.Action(UUID.randomUUID().toString(), "reminder_email", "applicant",
        "Hello", java.util.List.of("f1"), org.enrollcheck.core.model.ActionStatus.APPROVED, "dana");
    assertThat(executor.execute(a, UUID.randomUUID().toString(), "p", action)).startsWith("outbox:");
    assertThat(data.messages(a)).singleElement().satisfies(m -> assertThat(m.body()).isEqualTo("Hello"));
    assertThat(data.messages(org.enrollcheck.core.store.OrgId.random())).isEmpty();
    assertThatThrownBy(() -> executor.execute(a, "s", "p", action)).isInstanceOf(IllegalStateException.class);

    // NFR-04: the same message stored twice (a retry after a commit whose answer was lost) is not an error.
    var message = new org.enrollcheck.core.store.OutboxMessage(UUID.randomUUID(), a, "s", "p",
        UUID.randomUUID().toString(), "reminder_email", "applicant", "Hi", "dana", Instant.now());
    data.add(message);
    data.add(message);
    assertThat(data.messages(a)).filteredOn(m -> m.id().equals(message.id())).hasSize(1);
  }

  /** LM-03, TI-01: one connection per organization and role, scoped by organization; removing one restores the default. */
  @Test
  void modelConnectionsArePerOrganizationAndRole() {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var store = new PgModelConnectionStore(db.dataSource());
    var a = orgs.create("Models A " + UUID.randomUUID()).orgId();
    var b = orgs.create("Models B " + UUID.randomUUID()).orgId();
    Instant t = Instant.parse("2026-12-05T12:00:00Z");
    var caps = new org.enrollcheck.core.llm.ModelConnection.Capabilities(true, true, java.util.Set.of("temperature"));
    store.save(new org.enrollcheck.core.store.OrgModelConnection(UUID.randomUUID(), a,
        org.enrollcheck.core.llm.ModelRole.REVIEWER, "openai-compatible", "https://models.example.org/v1", "m1",
        "v1:sealed", caps, t, t));
    // Saving again replaces the organization's connection for that role.
    store.save(new org.enrollcheck.core.store.OrgModelConnection(UUID.randomUUID(), a,
        org.enrollcheck.core.llm.ModelRole.REVIEWER, "openai-compatible", "https://models.example.org/v1", "m2",
        null, caps, t, t.plusSeconds(5)));

    assertThat(store.find(a, org.enrollcheck.core.llm.ModelRole.REVIEWER)).hasValueSatisfying(c -> {
      assertThat(c.modelId()).isEqualTo("m2");
      assertThat(c.encryptedKey()).isNull();
      assertThat(c.capabilities()).isEqualTo(caps);
      assertThat(c.updatedAt()).isEqualTo(t.plusSeconds(5));
    });
    assertThat(store.list(a)).hasSize(1);
    assertThat(store.find(b, org.enrollcheck.core.llm.ModelRole.REVIEWER)).isEmpty();
    assertThat(store.list(b)).isEmpty();
    assertThat(store.delete(b, org.enrollcheck.core.llm.ModelRole.REVIEWER)).as("not B's to delete").isFalse();
    assertThat(store.delete(a, org.enrollcheck.core.llm.ModelRole.REVIEWER)).isTrue();
    assertThat(store.find(a, org.enrollcheck.core.llm.ModelRole.REVIEWER)).isEmpty();
  }
}
