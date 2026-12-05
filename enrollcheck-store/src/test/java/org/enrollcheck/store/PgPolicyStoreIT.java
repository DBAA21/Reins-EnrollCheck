package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyDocument.Status;
import org.enrollcheck.core.store.PolicyJobs;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * KL-01, KL-02, DR-12, TI-01 and review findings 1 and 11 on a real PostgreSQL: the policy tables follow the
 * conventions, documents and passages are scoped by organization, concurrent claims never share a job, a result is
 * recorded only under its claim token, REMOVING wins, and the app role can't delete a document row.
 */
@Tag("integration")
class PgPolicyStoreIT {

  static PostgreSQLContainer pg;
  static PgDatabase db;
  static PgPolicyStore store;
  static PgPolicyJobs jobs;
  static PgOrganizationStore orgs;
  static final Duration STALE = Duration.ofMinutes(6);

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer(PgStoresIT.IMAGE);
    pg.start();
    try (Connection c = owner()) {
      c.createStatement().execute("create role enrollcheck_app login password 'app-test-only'");
      c.createStatement().execute("grant usage on schema public to enrollcheck_app");
    }
    db = PgDatabase.start(new PgDatabase.Settings(pg.getJdbcUrl(), "enrollcheck_app", "app-test-only",
        pg.getUsername(), pg.getPassword(), Duration.ofSeconds(5), 10));
    store = new PgPolicyStore(db.dataSource());
    jobs = new PgPolicyJobs(db.dataSource());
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

  static Connection owner() throws Exception {
    return DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
  }

  static OrgId org() {
    return orgs.create("Policies " + UUID.randomUUID()).orgId();
  }

  /** Far in the past, so these jobs come before any other test's and the claim order is deterministic. */
  static Instant t(long seconds) {
    return Instant.parse("2000-01-01T00:00:00Z").plusSeconds(seconds);
  }

  static PolicyDocument upload(OrgId org, String plugin, Instant at) {
    UUID id = UUID.randomUUID();
    var d = PolicyDocument.queued(id, org, plugin, "rules.md", "knowledge/" + id + "/rules.md", 42, at, "dana");
    store.add(d);
    return d;
  }

  static List<Passage> passages(UUID id, int n) {
    List<Passage> out = new ArrayList<>();
    for (int i = 1; i <= n; i++) {
      out.add(new Passage("policy:" + id + "#" + i, "Section " + i, "Text " + i, "rules.md"));
    }
    return out;
  }

  /** Claims until the given document's job comes up (other tests' leftovers are recorded as failed). */
  static PolicyJobs.Job claim(PolicyDocument d, Instant now) {
    for (int i = 0; i < 100; i++) {
      var job = jobs.claim(now, STALE).orElseThrow();
      if (job.document().id().equals(d.id())) {
        return job;
      }
      jobs.recordFailed(job.document().id(), job.token(), "set aside by a test", now);
    }
    throw new AssertionError("no job for " + d.id());
  }

  @Test
  void theMigrationAddsThePolicyTablesWithTheConventions() throws Exception {
    try (Connection c = owner()) {
      var rs = c.createStatement().executeQuery(
          "select version from flyway_schema_history where success order by installed_rank");
      List<String> versions = new ArrayList<>();
      while (rs.next()) {
        versions.add(rs.getString(1));
      }
      assertThat(versions).contains("5");
      // DR-02 on the new tables: uuid primary key id, timestamptz for every *_at column and not_before.
      var cols = c.createStatement().executeQuery("""
          select table_name, column_name, data_type from information_schema.columns
          where table_schema = 'public' and table_name in ('policy_documents', 'policy_passages')
          """);
      int checked = 0;
      while (cols.next()) {
        String col = cols.getString("column_name");
        String type = cols.getString("data_type");
        if (col.equals("id") || col.equals("org_id") || col.equals("document_id") || col.equals("claim_token")) {
          assertThat(type).as(cols.getString("table_name") + "." + col).isEqualTo("uuid");
          checked++;
        }
        if (col.endsWith("_at") || col.equals("not_before")) {
          assertThat(type).as(cols.getString("table_name") + "." + col).isEqualTo("timestamp with time zone");
          checked++;
        }
      }
      assertThat(checked).isGreaterThanOrEqualTo(9);
    }
  }

  @Test
  void documentsAndPassagesAreScopedByOrganization() {
    var a = org();
    var b = org();
    var d = upload(a, "p", t(1));
    var job = claim(d, t(10));
    assertThat(jobs.recordReady(d.id(), job.token(), passages(d.id(), 2), t(11))).isTrue();

    assertThat(store.list(a)).extracting(PolicyDocument::id).containsExactly(d.id());
    assertThat(store.list(b)).isEmpty();
    assertThat(store.find(a, d.id())).hasValueSatisfying(x -> {
      assertThat(x.status()).isEqualTo(Status.READY);
      assertThat(x.passageCount()).isEqualTo(2);
      assertThat(x.attempts()).isEqualTo(1);
      assertThat(x.uploadedBy()).isEqualTo("dana");
    });
    assertThat(store.find(b, d.id())).isEmpty();
    assertThat(store.requestRemoval(b, d.id())).isFalse();
    assertThat(store.readyPassages(a, "p")).extracting(p -> p.passage().chunkId())
        .containsExactly("policy:" + d.id() + "#1", "policy:" + d.id() + "#2");
    assertThat(store.readyPassages(a, "p").get(0).passage().source()).isEqualTo("rules.md");
    assertThat(store.readyPassages(b, "p")).isEmpty();
    assertThat(store.readyPassages(a, "other-plugin")).isEmpty();
    assertThat(store.snapshot(a, "p").passageIds()).hasSize(2);
  }

  @Test
  void aPassageCanOnlyPointAtADocumentOfItsOwnOrganization() throws Exception {
    var a = org();
    var b = org();
    var d = upload(a, "p", t(2));
    try (Connection c = db.dataSource().getConnection()) {
      var ps = c.prepareStatement("insert into policy_passages (id, org_id, document_id, seq, chunk_id, section, text) "
          + "values (?, ?, ?, 0, 'policy:x#1', 's', 't')");
      ps.setObject(1, UUID.randomUUID());
      ps.setObject(2, b.value());
      ps.setObject(3, d.id());
      assertThatThrownBy(ps::executeUpdate).isInstanceOf(java.sql.SQLException.class)
          .hasMessageContaining("policy_passages_document");
    }
  }

  @Test
  void concurrentClaimsNeverShareAJob() throws Exception {
    var a = org();
    Set<UUID> mine = new HashSet<>();
    for (int i = 0; i < 20; i++) {
      mine.add(upload(a, "p", t(100 + i)).id());
    }
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Callable<List<UUID>>> claimers = new ArrayList<>();
      for (int t = 0; t < 8; t++) {
        claimers.add(() -> {
          List<UUID> got = new ArrayList<>();
          for (var job = jobs.claim(t(1000), STALE); job.isPresent(); job = jobs.claim(t(1000), STALE)) {
            got.add(job.get().document().id());
          }
          return got;
        });
      }
      List<UUID> all = new ArrayList<>();
      for (Future<List<UUID>> f : pool.invokeAll(claimers)) {
        all.addAll(f.get());
      }
      assertThat(all).doesNotHaveDuplicates().containsAll(mine);
      assertThat(Collections.frequency(all.stream().map(mine::contains).toList(), true)).isEqualTo(20);
    } finally {
      pool.shutdownNow();
    }
    for (UUID id : mine) {
      var d = store.find(a, id).orElseThrow();
      assertThat(d.status()).isEqualTo(Status.INDEXING);
      assertThat(d.attempts()).isEqualTo(1);
      jobs.recordFailed(id, d.claimToken(), "set aside by a test", t(1000));
    }
  }

  @Test
  void readyIsRecordedOnlyUnderTheCurrentTokenInOneTransaction() {
    var a = org();
    var d = upload(a, "p", t(3));
    var first = claim(d, t(10));
    var again = claim(d, t(10).plus(STALE).plusSeconds(1)); // stale: claimed again
    assertThat(again.document().attempts()).isEqualTo(2);

    assertThat(jobs.recordReady(d.id(), first.token(), passages(d.id(), 3), t(500))).isFalse();
    assertThat(store.readyPassages(a, "p")).as("nothing half-written").isEmpty();
    assertThat(store.find(a, d.id()).orElseThrow().status()).isEqualTo(Status.INDEXING);
    assertThat(jobs.recordReady(d.id(), again.token(), passages(d.id(), 3), t(500))).isTrue();
    assertThat(store.readyPassages(a, "p")).hasSize(3);
    assertThat(jobs.recordReady(d.id(), again.token(), passages(d.id(), 1), t(501))).as("token spent").isFalse();
  }

  @Test
  void aTransientFailureRequeuesUntilItsTime() {
    var a = org();
    var d = upload(a, "p", t(4));
    var job = claim(d, t(10));
    assertThat(jobs.requeue(d.id(), job.token(), "The search index was not available.", t(5000))).isTrue();
    assertThat(store.find(a, d.id())).hasValueSatisfying(x -> {
      assertThat(x.status()).isEqualTo(Status.QUEUED);
      assertThat(x.notBefore()).isEqualTo(t(5000));
      assertThat(x.claimToken()).isNull();
    });
    var later = claim(d, t(5000));
    assertThat(later.document().attempts()).isEqualTo(2);
    assertThat(jobs.recordFailed(d.id(), later.token(), "Indexing took too long.", t(5001))).isTrue();
    assertThat(store.find(a, d.id()).orElseThrow().error()).isEqualTo("Indexing took too long.");
  }

  @Test
  void removingWinsAndLeavesATombstone() {
    var a = org();
    var d = upload(a, "p", t(5));
    var indexing = claim(d, t(10));
    assertThat(store.requestRemoval(a, d.id())).isTrue();
    assertThat(store.list(a)).as("hidden at once").isEmpty();
    assertThat(jobs.recordReady(d.id(), indexing.token(), passages(d.id(), 2), t(11))).isFalse();
    assertThat(jobs.recordFailed(d.id(), indexing.token(), "x", t(11))).isFalse();

    var removal = claim(d, t(12));
    assertThat(removal.kind()).isEqualTo(PolicyJobs.Kind.REMOVE);
    assertThat(jobs.recordRemoved(d.id(), removal.token(), t(13))).isTrue();
    assertThat(store.find(a, d.id())).hasValueSatisfying(x -> {
      assertThat(x.status()).isEqualTo(Status.REMOVED);
      assertThat(x.fileName()).isEqualTo("rules.md");
      assertThat(x.passageCount()).isZero();
    });
    assertThat(store.requestRemoval(a, d.id())).isFalse();
  }

  @Test
  void removalDeletesTheReadyPassages() {
    var a = org();
    var d = upload(a, "p", t(6));
    var job = claim(d, t(10));
    jobs.recordReady(d.id(), job.token(), passages(d.id(), 2), t(11));
    assertThat(store.requestRemoval(a, d.id())).isTrue();
    assertThat(store.readyPassages(a, "p")).as("never searched again").isEmpty();
    var removal = claim(d, t(12));
    assertThat(jobs.recordRemoved(d.id(), removal.token(), t(13))).isTrue();
    assertThat(passageRows(d.id())).isZero();
  }

  static int passageRows(UUID documentId) {
    try (Connection c = owner()) {
      var ps = c.prepareStatement("select count(*) from policy_passages where document_id = ?");
      ps.setObject(1, documentId);
      var rs = ps.executeQuery();
      rs.next();
      return rs.getInt(1);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  @Test
  void theAppRoleNeverDeletesADocumentAndPassagesCascadeWithTheirDocument() throws Exception {
    var a = org();
    var d = upload(a, "p", t(7));
    var job = claim(d, t(10));
    jobs.recordReady(d.id(), job.token(), passages(d.id(), 2), t(11));
    try (Connection c = db.dataSource().getConnection()) {
      assertThatThrownBy(() -> c.createStatement().executeUpdate("delete from policy_documents"))
          .isInstanceOf(java.sql.SQLException.class).hasMessageContaining("permission denied");
    }
    // Offboarding (DR-16) deletes as the owner; the passages go with the document.
    try (Connection c = owner()) {
      var ps = c.prepareStatement("delete from policy_documents where id = ?");
      ps.setObject(1, d.id());
      assertThat(ps.executeUpdate()).isEqualTo(1);
    }
    assertThat(passageRows(d.id())).isZero();
  }
}
