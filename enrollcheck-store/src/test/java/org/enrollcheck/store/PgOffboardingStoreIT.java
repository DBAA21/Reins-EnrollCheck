package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.enrollcheck.core.offboarding.OffboardingJob;
import org.enrollcheck.core.offboarding.OffboardingStore;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DR-16 on a real PostgreSQL (V12): the guarded delete_organization_data function (refuses an ACTIVE organization,
 * one transaction, idempotent, covers every organization-owned table), DS-02 still enforced for the app role, the
 * job queue's fencing, and the background reads that skip a deleting organization.
 */
@Tag("integration")
class PgOffboardingStoreIT {

  static PostgreSQLContainer pg;
  static PgDatabase db;
  static PgOffboardingStore store;
  /** The platform admin who asks for deletions (request_organization_deletion checks the requester). */
  static final UUID root = UUID.randomUUID();
  static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer(PgStoresIT.IMAGE);
    pg.start();
    try (Connection c = owner()) {
      c.createStatement().execute("create role enrollcheck_app login password 'app-test-only'");
      c.createStatement().execute("grant usage on schema public to enrollcheck_app");
    }
    db = PgDatabase.start(new PgDatabase.Settings(pg.getJdbcUrl(), "enrollcheck_app", "app-test-only",
        pg.getUsername(), pg.getPassword(), Duration.ofSeconds(5), 4));
    store = new PgOffboardingStore(db.dataSource());
    try (Connection c = owner()) {
      exec(c, "insert into users (id, org_id, name, email, role, password_hash, created_at) "
          + "values (?, null, 'root', 'root@example.org', 'PLATFORM_ADMIN', 'h', now())", root);
    }
  }

  /** Claims the job and moves it to DATABASE, as the actor would; answers the claim's token. */
  static UUID atDatabase(UUID jobId) {
    OffboardingJob claimed = claimJob(jobId, NOW.plus(Duration.ofDays(1)));
    assertThat(store.advance(jobId, claimed.token(), OffboardingJob.Step.DATABASE, Map.of(), NOW)).isTrue();
    return claimed.token();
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

  static Connection owner() throws SQLException {
    return DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
  }

  static Connection app() throws SQLException {
    return DriverManager.getConnection(pg.getJdbcUrl(), "enrollcheck_app", "app-test-only");
  }

  static void exec(Connection c, String sql, Object... args) throws SQLException {
    try (var ps = c.prepareStatement(sql)) {
      for (int i = 0; i < args.length; i++) {
        ps.setObject(i + 1, args[i]);
      }
      ps.execute();
    }
  }

  static long count(String sql, Object... args) throws SQLException {
    try (Connection c = owner(); var ps = c.prepareStatement(sql)) {
      for (int i = 0; i < args.length; i++) {
        ps.setObject(i + 1, args[i]);
      }
      try (var rs = ps.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  /** One organization with a row in every organization-owned table, a session and a sign-in attempt. */
  record Seeded(OrgId org, String email, String accountKey) {}

  static Seeded seed(String name) throws Exception {
    UUID org = UUID.randomUUID();
    String email = name.toLowerCase().replace(' ', '-') + "-" + org + "@example.org";
    UUID packet = UUID.randomUUID();
    UUID session = UUID.randomUUID();
    UUID doc = UUID.randomUUID();
    String ts = "2026-12-01T10:00:00Z";
    try (Connection c = owner()) {
      exec(c, "insert into organizations (id, name, created_at) values (?, ?, ?::timestamptz)", org, name, ts);
      exec(c, "insert into organization_plugins (id, org_id, plugin_id, enabled_at) values (?, ?, 'p', ?::timestamptz)",
          UUID.randomUUID(), org, ts);
      exec(c, "insert into users (id, org_id, name, email, role, password_hash, created_at) "
          + "values (?, ?, 'n', ?, 'ORG_ADMIN', 'h', ?::timestamptz)", UUID.randomUUID(), org, email, ts);
      exec(c, "insert into packets (id, org_id, plugin_id, status, created_at, data) "
          + "values (?, ?, 'p', 'DONE', ?::timestamptz, '{}'::jsonb)", packet, org, ts);
      exec(c, "insert into review_runs (id, org_id, packet_id, status, finished_at, report) "
          + "values (?, ?, ?, 'COMPLETED', ?::timestamptz, '{}'::jsonb)", session, org, packet, ts);
      exec(c, "insert into finding_marks (id, org_id, packet_id, kind, finding_id, user_name, marked_at) "
          + "values (?, ?, ?, 'REVIEWED', 'f1', 'n', ?::timestamptz)", UUID.randomUUID(), org, packet, ts);
      exec(c, "insert into audit_events (id, org_id, session_id, seq, occurred_at, actor, event_type, payload) "
          + "values (?, ?, ?, 1, ?::timestamptz, 'a', 'SESSION_STARTED', '{}'::jsonb)", UUID.randomUUID(), org,
          session, ts);
      exec(c, "insert into audit_events (id, org_id, session_id, seq, occurred_at, actor, event_type, payload, "
          + "input_tokens, output_tokens) values (?, ?, ?, 2, ?::timestamptz, 'a', 'LLM_RESPONSE', '{}'::jsonb, 10, 3)",
          UUID.randomUUID(), org, session, ts);
      exec(c, "insert into outbox_messages (id, org_id, action_id, body, created_at) values (?, ?, ?, 'b', "
          + "?::timestamptz)", UUID.randomUUID(), org, UUID.randomUUID().toString(), ts);
      UUID action = UUID.randomUUID();
      exec(c, "insert into approval_requests (id, org_id, session_id, packet_id, plugin_id, action, state, created_at, "
          + "next_due_at, version) values (?, ?, ?, ?, 'p', ?::jsonb, 'OPEN', ?::timestamptz, ?::timestamptz, 1)",
          action, org, session, packet, "{\"actionId\":\"" + action + "\",\"actionType\":\"t\",\"draft\":\"d\","
              + "\"findingIds\":[],\"status\":\"PENDING_APPROVAL\"}", ts, ts);
      exec(c, "insert into model_connections (id, org_id, role, provider, model_id, encrypted_key, capabilities, "
          + "tested_at, updated_at) values (?, ?, 'REVIEWER', 'OPENAI_COMPATIBLE', 'm', 'ciphertext', '{}'::jsonb, "
          + "?::timestamptz, ?::timestamptz)", UUID.randomUUID(), org, ts, ts);
      exec(c, "insert into policy_documents (id, org_id, plugin_id, file_name, file_key, size_bytes, uploaded_at, "
          + "status) values (?, ?, 'p', 'x.md', 'k', 1, ?::timestamptz, 'READY')", doc, org, ts);
      exec(c, "insert into policy_passages (id, org_id, document_id, seq, chunk_id, section, text) "
          + "values (?, ?, ?, 0, ?, 's', 't')", UUID.randomUUID(), org, doc, "policy:" + doc + "#0");
      exec(c, "insert into requirement_overrides (id, org_id, plugin_id, kind, requirement_id, description, "
          + "document_type, policy_document_id, policy_chunk_id, created_at) values (?, ?, 'p', 'ADD', 'ORG-1', 'd', "
          + "'t', ?, ?, ?::timestamptz)", UUID.randomUUID(), org, doc, "policy:" + doc + "#0", ts);
      exec(c, "insert into spring_session (primary_id, session_id, creation_time, last_access_time, "
          + "max_inactive_interval, expiry_time, principal_name) values (?, ?, 1, 1, 1800, 9999999999999, ?)",
          UUID.randomUUID().toString(), UUID.randomUUID().toString(), email.toUpperCase());
      exec(c, "insert into sign_in_attempts (id, account_key, ip_key, attempted_at, outcome) "
          + "values (?, ?, 'ip', ?::timestamptz, 'FAILED')", UUID.randomUUID(), "key-" + org, ts);
    }
    return new Seeded(new OrgId(org), email, "key-" + org);
  }

  /** Rows per organization-owned table, plus the session and attempt rows found by email and key. */
  static Map<String, Long> footprint(Seeded s) throws Exception {
    Map<String, Long> out = new LinkedHashMap<>();
    for (String t : store.orgTables()) {
      out.put(t, count("select count(*) from " + t + " where org_id = ?", s.org().value()));
    }
    out.put("organizations", count("select count(*) from organizations where id = ?", s.org().value()));
    out.put("spring_session", count("select count(*) from spring_session where lower(principal_name) = ?", s.email()));
    out.put("sign_in_attempts", count("select count(*) from sign_in_attempts where account_key = ?", s.accountKey()));
    return out;
  }

  @Test
  void theFunctionDeletesOneDeletingOrganizationEverywhereAndLeavesTheOtherAlone() throws Exception {
    Seeded a = seed("Off A");
    Seeded b = seed("Off B");
    Map<String, Long> bBefore = footprint(b);
    assertThat(footprint(a).values()).as("A has a row in every place").allMatch(n -> n > 0);

    OffboardingJob job = store.request(a.org(), root, NOW);
    assertThat(job.state()).isEqualTo(OffboardingJob.State.QUEUED);
    assertThat(job.step()).isEqualTo(OffboardingJob.Step.DRAIN);
    assertThat(store.accountEmails(a.org())).containsExactly(a.email());

    UUID token = atDatabase(job.jobId());
    Map<String, Long> counts = store.deleteOrganizationData(a.org(), job.jobId(), token, List.of(a.accountKey()));
    assertThat(counts).containsEntry("audit_events", 2L).containsEntry("spring_session", 1L)
        .containsEntry("sign_in_attempts", 1L).containsEntry("organizations", 1L);
    assertThat(footprint(a).values()).as("nothing of A remains").allMatch(n -> n == 0);
    assertThat(store.leftovers(a.org())).isEmpty();
    assertThat(footprint(b)).as("B is untouched").isEqualTo(bBefore);

    // The record keeps the counts and A's monthly usage (DR-15), written in the same transaction.
    OffboardingJob after = store.job(job.jobId()).orElseThrow();
    assertThat(after.counts()).containsEntry("packets", 1L);
    assertThat(after.usage()).singleElement().satisfies(u -> {
      assertThat(u.month()).hasToString("2026-12");
      assertThat(u.reviews()).isEqualTo(1);
      assertThat(u.llmCalls()).isEqualTo(1);
      assertThat(u.inputTokens()).isEqualTo(10);
    });

    // Idempotent: again, nothing happens and nothing fails.
    assertThat(store.deleteOrganizationData(a.org(), job.jobId(), token, List.of(a.accountKey())).values())
        .allMatch(n -> n == 0);
    assertThat(store.job(job.jobId()).orElseThrow().counts()).as("nothing counted twice").containsEntry("packets", 1L)
        .containsEntry("audit_events", 2L);
    assertThat(footprint(b)).isEqualTo(bBefore);
  }

  @Test
  void theFunctionRefusesAnActiveOrganization() throws Exception {
    Seeded a = seed("Off active");
    Map<String, Long> before = footprint(a);
    assertThatThrownBy(() -> store.deleteOrganizationData(a.org(), UUID.randomUUID(), UUID.randomUUID(),
        List.of(a.accountKey()))).hasStackTraceContaining("no deletion job holds");
    // Called directly by the app role too.
    try (Connection c = app(); var ps = c.prepareStatement("select delete_organization_data(?, ?, ?, '{}')")) {
      ps.setObject(1, a.org().value());
      ps.setObject(2, UUID.randomUUID());
      ps.setObject(3, UUID.randomUUID());
      assertThatThrownBy(ps::executeQuery).isInstanceOf(SQLException.class).hasMessageContaining("no deletion job");
    }
    assertThat(footprint(a)).isEqualTo(before);
    // A job at DATABASE for an organization that is ACTIVE (only the owner could set this up) is refused too.
    OffboardingJob job = store.request(a.org(), root, NOW);
    UUID token = atDatabase(job.jobId());
    try (Connection c = owner()) {
      exec(c, "update organizations set lifecycle = 'ACTIVE' where id = ?", a.org().value());
    }
    assertThatThrownBy(() -> store.deleteOrganizationData(a.org(), job.jobId(), token, List.of(a.accountKey())))
        .hasStackTraceContaining("is not being deleted");
    assertThat(footprint(a)).isEqualTo(before);
  }

  @Test
  void aFailureHalfwayDeletesNothing() throws Exception {
    Seeded a = seed("Off atomic");
    OffboardingJob job = store.request(a.org(), root, NOW);
    UUID token = atDatabase(job.jobId());
    Map<String, Long> before = footprint(a);
    try (Connection c = owner()) {
      // The last delete fails; every delete before it must be rolled back.
      c.createStatement().execute("""
          create function refuse_org_delete() returns trigger language plpgsql as $$
          begin raise exception 'refused for the test'; end $$""");
      c.createStatement().execute("create trigger refuse_org_delete before delete on organizations "
          + "for each row execute function refuse_org_delete()");
    }
    try {
      assertThatThrownBy(() -> store.deleteOrganizationData(a.org(), job.jobId(), token, List.of(a.accountKey())))
          .hasStackTraceContaining("refused for the test");
      assertThat(footprint(a)).isEqualTo(before);
    } finally {
      try (Connection c = owner()) {
        c.createStatement().execute("drop trigger refuse_org_delete on organizations");
        c.createStatement().execute("drop function refuse_org_delete()");
      }
    }
    store.deleteOrganizationData(a.org(), job.jobId(), token, List.of(a.accountKey()));
    assertThat(footprint(a).values()).allMatch(n -> n == 0);
  }

  /**
   * The coverage check: every table with an org_id column or a foreign key to organizations must be deleted by the
   * function, so a table added later without it fails here (and VERIFY would report its rows).
   */
  @Test
  void theFunctionCoversEveryOrganizationOwnedTable() throws Exception {
    Set<String> owned = new TreeSet<>(store.orgTables());
    try (Connection c = owner()) {
      var rs = c.createStatement().executeQuery("""
          select distinct cl.relname from pg_constraint k
          join pg_class cl on cl.oid = k.conrelid
          where k.contype = 'f' and k.confrelid = 'organizations'::regclass""");
      while (rs.next()) {
        owned.add(rs.getString(1));
      }
      var def = c.createStatement().executeQuery(
          "select pg_get_functiondef('delete_organization_data(uuid, uuid, uuid, text[])'::regprocedure)");
      def.next();
      String body = def.getString(1).toLowerCase();
      assertThat(owned).as("tables found in the catalog").contains("packets", "audit_events", "requirement_overrides",
          "policy_passages", "users", "model_connections");
      List<String> missing = new ArrayList<>();
      for (String t : owned) {
        if (!body.contains("delete from " + t + " where org_id = p_org")) {
          missing.add(t);
        }
      }
      for (String t : List.of("organizations where id = p_org", "spring_session", "sign_in_attempts")) {
        if (!body.contains("delete from " + t)) {
          missing.add(t);
        }
      }
      assertThat(missing).as("organization-owned tables the function doesn't delete").isEmpty();
      // Children before parents.
      assertThat(body.indexOf("delete from requirement_overrides"))
          .isLessThan(body.indexOf("delete from policy_documents"));
      assertThat(body.indexOf("delete from users")).isLessThan(body.indexOf("delete from organizations"))
          .isGreaterThan(body.indexOf("delete from spring_session"));
    }
  }

  @Test
  void theFunctionIsGuardedAndTheAppRoleStillCantDelete() throws Exception {
    try (Connection c = owner()) {
      var rs = c.createStatement().executeQuery("""
          select p.prosecdef, pg_get_userbyid(p.proowner), p.proconfig::text,
                 has_function_privilege('public', p.oid, 'execute'),
                 has_function_privilege('enrollcheck_app', p.oid, 'execute')
          from pg_proc p where p.proname = 'delete_organization_data'""");
      assertThat(rs.next()).isTrue();
      assertThat(rs.getBoolean(1)).as("security definer").isTrue();
      assertThat(rs.getString(2)).as("owned by the migration owner").isEqualTo(pg.getUsername());
      assertThat(rs.getString(3)).as("search_path pinned").contains("search_path=public, pg_temp");
      assertThat(rs.getBoolean(4)).as("not executable by public").isFalse();
      assertThat(rs.getBoolean(5)).as("executable by the app role").isTrue();
    }
    // DS-02: the app role has no DELETE on the insert-only tables, before or after V12.
    try (Connection c = app()) {
      for (String t : List.of("packets", "review_runs", "finding_marks", "approval_requests", "audit_events",
          "outbox_messages", "policy_documents", "requirement_overrides", "org_offboardings")) {
        assertThatThrownBy(() -> c.createStatement().execute("delete from " + t + " where false")).as(t)
            .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
      }
      assertThatThrownBy(() -> c.createStatement().execute("update audit_events set actor = 'x' where false"))
          .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
    }
  }

  @Test
  void theJobIsFencedByItsClaimToken() throws Exception {
    Seeded a = seed("Off fenced");
    OffboardingJob job = store.request(a.org(), root, NOW);
    assertThatThrownBy(() -> store.request(a.org(), root, NOW))
        .isInstanceOf(OffboardingStore.NotActiveException.class);
    assertThatThrownBy(() -> store.request(OrgId.random(), root, NOW))
        .isInstanceOf(OffboardingStore.NotActiveException.class);

    OffboardingJob claimed = claimJob(job.jobId(), NOW);
    UUID token = claimed.token();
    assertThat(claimed.state()).isEqualTo(OffboardingJob.State.RUNNING);
    assertThat(store.advance(job.jobId(), UUID.randomUUID(), OffboardingJob.Step.GRAPH, Map.of(), NOW))
        .as("a stale token changes nothing").isFalse();
    assertThat(store.advance(job.jobId(), token, OffboardingJob.Step.GRAPH, Map.of("graph_nodes", 3L), NOW)).isTrue();
    assertThat(store.job(job.jobId()).orElseThrow().step()).isEqualTo(OffboardingJob.Step.GRAPH);

    // A transient failure: QUEUED until not_before, then claimed again with a new token; the old one is dead.
    assertThat(store.requeue(job.jobId(), token, "The graph was not available.", NOW.plusSeconds(60), NOW)).isTrue();
    assertThat(store.job(job.jobId()).orElseThrow().attempts()).isEqualTo(1);
    OffboardingJob again = claimJob(job.jobId(), NOW.plusSeconds(61));
    assertThat(again.token()).isNotEqualTo(token);
    assertThat(again.step()).as("resumes at its step").isEqualTo(OffboardingJob.Step.GRAPH);
    assertThat(store.fail(job.jobId(), token, "x", NOW)).isFalse();

    // A RUNNING job whose actor died is claimed again once stale.
    OffboardingJob stale = claimJob(job.jobId(), NOW.plus(Duration.ofHours(2)));
    assertThat(stale.token()).isNotEqualTo(again.token());

    assertThat(store.fail(job.jobId(), stale.token(), "The files could not be deleted.", NOW)).isTrue();
    OffboardingJob failed = store.job(job.jobId()).orElseThrow();
    assertThat(failed.state()).isEqualTo(OffboardingJob.State.FAILED);
    assertThat(failed.lastError()).isEqualTo("The files could not be deleted.");
    assertThat(count("select count(*) from organizations where id = ? and lifecycle = 'DELETING'", a.org().value()))
        .as("stays locked").isEqualTo(1);
    assertThat(store.retry(job.jobId(), NOW)).isTrue();
    assertThat(store.retry(job.jobId(), NOW)).as("only a FAILED job").isFalse();
    OffboardingJob retried = store.job(job.jobId()).orElseThrow();
    assertThat(retried.state()).isEqualTo(OffboardingJob.State.QUEUED);
    assertThat(retried.attempts()).isZero();

    OffboardingJob last = claimJob(job.jobId(), NOW.plus(Duration.ofHours(3)));
    assertThat(store.advance(job.jobId(), last.token(), OffboardingJob.Step.DONE, Map.of(), NOW)).isTrue();
    OffboardingJob done = store.job(job.jobId()).orElseThrow();
    assertThat(done.state()).isEqualTo(OffboardingJob.State.DONE);
    assertThat(done.counts()).containsEntry("graph_nodes", 3L);
    assertThat(done.finishedAt()).isNotNull();
  }

  /** Claims until this test's job comes up (other tests' jobs may be queued too). */
  private static OffboardingJob claimJob(UUID jobId, Instant at) {
    for (int i = 0; i < 20; i++) {
      var j = store.claim(at, Duration.ofMinutes(10));
      if (j.isEmpty()) {
        break;
      }
      if (j.get().jobId().equals(jobId)) {
        return j.get();
      }
    }
    throw new AssertionError("job " + jobId + " was not claimed");
  }

  @Test
  void backgroundReadsSkipADeletingOrganization() throws Exception {
    Seeded a = seed("Off background");
    Seeded b = seed("Off background B");
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var approvals = new PgApprovalStore(db.dataSource());
    var packets = new PgPacketData(db.dataSource());
    try (Connection c = owner()) {
      exec(c, "update policy_documents set status = 'QUEUED' where org_id in (?, ?)", a.org().value(), b.org().value());
    }
    assertThat(orgs.active(a.org())).isTrue();
    assertThat(approvals.unfinished()).extracting(r -> r.orgId()).contains(a.org(), b.org());
    assertThat(packets.withStatus(List.of("DONE"))).extracting(r -> r.orgId()).contains(a.org(), b.org());

    store.request(a.org(), root, NOW);

    assertThat(orgs.active(a.org())).isFalse();
    assertThat(orgs.active(b.org())).isTrue();
    assertThat(approvals.unfinished()).extracting(r -> r.orgId()).doesNotContain(a.org()).contains(b.org());
    assertThat(packets.withStatus(List.of("DONE"))).extracting(r -> r.orgId()).doesNotContain(a.org())
        .contains(b.org());
    var jobs = new PgPolicyJobs(db.dataSource());
    List<OrgId> claimed = new ArrayList<>();
    for (var j = jobs.claim(NOW, Duration.ofMinutes(5)); j.isPresent(); j = jobs.claim(NOW, Duration.ofMinutes(5))) {
      claimed.add(j.get().document().orgId());
    }
    assertThat(claimed).contains(b.org()).doesNotContain(a.org());
  }

  // ---- spec review finding 2: no deletion without a platform admin's request and the job's own claim ----------

  @Test
  void theAppRoleCantLockAnOrganizationOrDeleteItWithoutARequest() throws Exception {
    Seeded a = seed("Off abuse");
    Map<String, Long> before = footprint(a);
    UUID orgAdmin;
    try (Connection c = owner(); var rs = c.prepareStatement("select id from users where org_id = ?")) {
      rs.setObject(1, a.org().value());
      var r = rs.executeQuery();
      r.next();
      orgAdmin = r.getObject(1, UUID.class);
    }
    try (Connection c = app()) {
      // The two-statement abuse: set the lifecycle, then call the function.
      assertThatThrownBy(() -> exec(c, "update organizations set lifecycle = 'DELETING' where id = ?",
          a.org().value())).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
      assertThatThrownBy(() -> exec(c, "select delete_organization_data(?, ?, ?, '{}')", a.org().value(),
          UUID.randomUUID(), UUID.randomUUID())).isInstanceOf(SQLException.class)
          .hasMessageContaining("no deletion job");
      // Nor can it make a job, change a job's organization, or delete an organization row itself.
      assertThatThrownBy(() -> exec(c, "insert into org_offboardings (id, org_id, requested_by, requested_at, state, "
          + "step, updated_at) values (?, ?, ?, now(), 'RUNNING', 'DATABASE', now())", UUID.randomUUID(),
          a.org().value(), root)).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
      assertThatThrownBy(() -> exec(c, "update org_offboardings set org_id = ? where false", a.org().value()))
          .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
      assertThatThrownBy(() -> exec(c, "update org_offboardings set usage = '[]' where false"))
          .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
      assertThatThrownBy(() -> exec(c, "delete from organizations where id = ?", a.org().value()))
          .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
      // The request function wants an active platform admin: an Org admin's id or an unknown one is refused.
      for (UUID requester : List.of(orgAdmin, UUID.randomUUID())) {
        assertThatThrownBy(() -> exec(c, "select request_organization_deletion(?, ?, ?, now())", a.org().value(),
            requester, UUID.randomUUID())).isInstanceOf(SQLException.class)
            .hasMessageContaining("only an active platform admin");
      }
      // What the app does need still works: renaming and saving settings (column-level UPDATE).
      exec(c, "update organizations set name = name, time_zone = 'UTC', settings_updated_at = now() where id = ?",
          a.org().value());
    }
    assertThatThrownBy(() -> store.request(a.org(), orgAdmin, NOW))
        .isInstanceOf(OffboardingStore.NotAllowedException.class);
    assertThat(count("select count(*) from organizations where id = ? and lifecycle = 'ACTIVE'", a.org().value()))
        .isEqualTo(1);
    assertThat(count("select count(*) from org_offboardings where org_id = ?", a.org().value())).isZero();
    assertThat(footprint(a)).isEqualTo(before);
  }

  @Test
  void theFunctionNeedsTheJobAtItsDatabaseStepUnderItsCurrentToken() throws Exception {
    Seeded a = seed("Off token");
    Map<String, Long> before = footprint(a);
    OffboardingJob job = store.request(a.org(), root, NOW);
    OffboardingJob claimed = claimJob(job.jobId(), NOW.plus(Duration.ofDays(1)));
    assertThatThrownBy(() -> store.deleteOrganizationData(a.org(), job.jobId(), claimed.token(), List.of()))
        .as("still at DRAIN").hasStackTraceContaining("no deletion job holds");
    store.advance(job.jobId(), claimed.token(), OffboardingJob.Step.DATABASE, Map.of(), NOW);
    assertThatThrownBy(() -> store.deleteOrganizationData(a.org(), job.jobId(), UUID.randomUUID(), List.of()))
        .as("a stale token").hasStackTraceContaining("no deletion job holds");
    Seeded other = seed("Off token other");
    assertThatThrownBy(() -> store.deleteOrganizationData(other.org(), job.jobId(), claimed.token(), List.of()))
        .as("another organization with this job").hasStackTraceContaining("no deletion job holds");
    assertThat(footprint(a)).isEqualTo(before);
    assertThat(store.deleteOrganizationData(a.org(), job.jobId(), claimed.token(), List.of(a.accountKey())))
        .containsEntry("organizations", 1L);
    assertThat(footprint(a).values()).allMatch(n -> n == 0);
    assertThat(footprint(other).values()).allMatch(n -> n > 0);
  }

  /** Spec review finding 3: a job that failed at VERIFY is retried from DATABASE, which runs again and goes on. */
  @Test
  void aRetryAfterVerifyRunsTheDatabaseStepAgain() throws Exception {
    Seeded a = seed("Off verify retry");
    OffboardingJob job = store.request(a.org(), root, NOW);
    UUID token = atDatabase(job.jobId());
    store.deleteOrganizationData(a.org(), job.jobId(), token, List.of(a.accountKey()));
    assertThat(store.advance(job.jobId(), token, OffboardingJob.Step.VERIFY, Map.of(), NOW)).isTrue();
    assertThat(store.fail(job.jobId(), token, "Data of the organization is still there: table packets.", NOW))
        .isTrue();
    assertThat(store.retry(job.jobId(), NOW)).isTrue();
    assertThat(store.job(job.jobId()).orElseThrow().step()).isEqualTo(OffboardingJob.Step.DATABASE);
    OffboardingJob again = claimJob(job.jobId(), NOW.plus(Duration.ofDays(2)));
    assertThat(store.deleteOrganizationData(a.org(), job.jobId(), again.token(), List.of(a.accountKey())).values())
        .as("the organization is gone; nothing fails").allMatch(n -> n == 0);
    assertThat(store.advance(job.jobId(), again.token(), OffboardingJob.Step.VERIFY, Map.of(), NOW)).isTrue();
    assertThat(store.leftovers(a.org())).isEmpty();
    assertThat(store.park(job.jobId(), again.token(), OffboardingJob.Step.SETTLE, Map.of(), NOW.plusSeconds(60),
        NOW)).isTrue();
    assertThat(store.claim(NOW.plusSeconds(30), Duration.ofMinutes(10))).as("parked until then")
        .map(OffboardingJob::jobId).isNotEqualTo(java.util.Optional.of(job.jobId()));
    OffboardingJob settle = claimJob(job.jobId(), NOW.plus(Duration.ofDays(3)));
    assertThat(settle.step()).isEqualTo(OffboardingJob.Step.SETTLE);
    assertThat(store.advance(job.jobId(), settle.token(), OffboardingJob.Step.DONE, Map.of(), NOW)).isTrue();
    OffboardingJob done = store.job(job.jobId()).orElseThrow();
    assertThat(done.state()).isEqualTo(OffboardingJob.State.DONE);
    assertThat(done.counts()).containsEntry("packets", 1L);
    assertThat(done.usage()).as("kept from the first run").isNotEmpty();
  }
}
