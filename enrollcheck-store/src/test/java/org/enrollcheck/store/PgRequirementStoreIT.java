package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyStore;
import org.enrollcheck.core.store.RequirementOverride;
import org.enrollcheck.core.store.RequirementStore;
import org.enrollcheck.core.store.RequirementStore.NewAddition;
import org.enrollcheck.core.store.RequirementStore.NewTightening;
import org.enrollcheck.core.store.RequirementStore.Saved;
import org.enrollcheck.core.store.ReviewSnapshot;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * KL-04, KL-05, TI-01 and review M4/M5 on a real PostgreSQL: the requirement change table follows the conventions,
 * ORG-n is never reused, a change cites the organization's own READY passage (and the schema refuses another
 * organization's document), one active value per check, undo keeps the row, the app role can't delete one, a cited
 * policy document can't be removed, and a save and a removal of its document exclude each other: two connections,
 * interleaved step by step, never both win.
 */
@Tag("integration")
class PgRequirementStoreIT {

  static PostgreSQLContainer pg;
  static PgDatabase db;
  static PgRequirementStore store;
  static PgPolicyStore policies;
  static PgPolicyJobs jobs;
  static PgOrganizationStore orgs;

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
    store = new PgRequirementStore(db.dataSource());
    policies = new PgPolicyStore(db.dataSource());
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
    return orgs.create("Requirements " + UUID.randomUUID()).orgId();
  }

  /** A READY policy document of {@code org} with two passages; returns its first passage id. */
  static synchronized String ready(OrgId org, String plugin) {
    UUID id = UUID.randomUUID();
    Instant at = Instant.parse("2000-01-01T00:00:00Z");
    policies.add(PolicyDocument.queued(id, org, plugin, "rules.md", "knowledge/" + id + "/rules.md", 42, at, "dana"));
    var job = jobs.claim(at.plusSeconds(1), Duration.ofMinutes(6)).orElseThrow();
    while (!job.document().id().equals(id)) {
      // Another test's removal: finish it, so this document's job comes up.
      jobs.recordRemoved(job.document().id(), job.token(), at);
      job = jobs.claim(at.plusSeconds(1), Duration.ofMinutes(6)).orElseThrow();
    }
    assertThat(jobs.recordReady(id, job.token(), List.of(
        new Passage("policy:" + id + "#1", "One", "Text one", "rules.md"),
        new Passage("policy:" + id + "#2", "Two", "Text two", "rules.md")), at.plusSeconds(2))).isTrue();
    return "policy:" + id + "#1";
  }

  static UUID doc(String chunkId) {
    return UUID.fromString(chunkId.substring("policy:".length(), chunkId.indexOf('#')));
  }

  static NewAddition addition(OrgId org, String chunk) {
    return new NewAddition(org, "p", "Our form on file", "form", chunk, "dana");
  }

  static NewTightening tightening(OrgId org, long value, String chunk) {
    return new NewTightening(org, "p", "R-1", "expiry", "issueDate", "months", "months", 2, value, 12, chunk, "dana");
  }

  static RequirementOverride done(Saved s) {
    assertThat(s).isInstanceOf(Saved.Done.class);
    return ((Saved.Done) s).override();
  }

  @Test
  void theMigrationAddsTheTableWithTheConventions() throws Exception {
    try (Connection c = owner()) {
      var cols = c.createStatement().executeQuery("""
          select column_name, data_type from information_schema.columns
          where table_schema = 'public' and table_name = 'requirement_overrides'
          """);
      int checked = 0;
      while (cols.next()) {
        String col = cols.getString(1);
        if (col.equals("id") || col.equals("org_id") || col.equals("policy_document_id")) {
          assertThat(cols.getString(2)).as(col).isEqualTo("uuid");
          checked++;
        }
        if (col.endsWith("_at")) {
          assertThat(cols.getString(2)).as(col).isEqualTo("timestamp with time zone");
          checked++;
        }
      }
      assertThat(checked).isEqualTo(5);
    }
  }

  @Test
  void orgNumbersAreNeverReused() {
    var a = org();
    String chunk = ready(a, "p");
    assertThat(done(store.add(addition(a, chunk))).requirementId()).isEqualTo("ORG-1");
    var second = done(store.add(addition(a, chunk)));
    assertThat(second.requirementId()).isEqualTo("ORG-2");
    assertThat(store.remove(a, second.id(), "dana")).isTrue();
    assertThat(done(store.add(addition(a, chunk))).requirementId()).isEqualTo("ORG-3");
    var b = org();
    assertThat(done(store.add(addition(b, ready(b, "p")))).requirementId()).isEqualTo("ORG-1");
  }

  @Test
  void concurrentAddsGetDistinctNumbers() throws Exception {
    var a = org();
    String chunk = ready(a, "p");
    var futures = new java.util.ArrayList<CompletableFuture<Saved>>();
    for (int i = 0; i < 8; i++) {
      futures.add(CompletableFuture.supplyAsync(() -> store.add(addition(a, chunk))));
    }
    var ids = futures.stream().map(CompletableFuture::join).map(PgRequirementStoreIT::done)
        .map(RequirementOverride::requirementId).sorted().toList();
    assertThat(ids).containsExactlyInAnyOrder("ORG-1", "ORG-2", "ORG-3", "ORG-4", "ORG-5", "ORG-6", "ORG-7", "ORG-8");
  }

  @Test
  void onlyTheOrganizationsOwnReadyPassageOfThePluginCanBeCited() {
    var a = org();
    var b = org();
    String own = ready(a, "p");
    String others = ready(b, "p");
    String otherPlugin = ready(a, "q");
    assertThat(store.add(addition(a, others))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.add(addition(a, otherPlugin))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.add(addition(a, "policy:" + doc(own) + "#9"))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.add(addition(a, "policy:not-a-uuid#1"))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.tighten(tightening(a, 6, others), o -> false)).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(policies.requestRemoval(a, doc(own))).isTrue();
    assertThat(store.add(addition(a, own))).isInstanceOf(Saved.PassageUnusable.class);
    assertThat(store.active(a, "p")).isEmpty();
  }

  @Test
  void theSchemaRefusesAnotherOrganizationsDocument() throws Exception {
    var a = org();
    var b = org();
    String others = ready(b, "p");
    try (Connection c = db.dataSource().getConnection()) {
      var ps = c.prepareStatement("insert into requirement_overrides (id, org_id, plugin_id, kind, requirement_id, "
          + "description, document_type, policy_document_id, policy_chunk_id, created_at) "
          + "values (?, ?, 'p', 'ADD', 'ORG-1', 'd', 'form', ?, ?, now())");
      ps.setObject(1, UUID.randomUUID());
      ps.setObject(2, a.value());
      ps.setObject(3, doc(others));
      ps.setString(4, others);
      assertThatThrownBy(ps::executeUpdate).isInstanceOf(java.sql.SQLException.class)
          .hasMessageContaining("requirement_overrides_policy");
    }
  }

  @Test
  void theAppRoleCantDeleteAChange() throws Exception {
    var a = org();
    var o = done(store.add(addition(a, ready(a, "p"))));
    try (Connection c = db.dataSource().getConnection()) {
      var ps = c.prepareStatement("delete from requirement_overrides where id = ?");
      ps.setObject(1, o.id());
      assertThatThrownBy(ps::executeUpdate).isInstanceOf(java.sql.SQLException.class)
          .hasMessageContaining("permission denied");
    }
  }

  @Test
  void oneActiveValuePerCheckUnlessTheOldOneNoLongerApplies() {
    var a = org();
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
    var a = org();
    var b = org();
    var o = done(store.add(addition(a, ready(a, "p"))));
    assertThat(store.remove(b, o.id(), "eve")).isFalse();
    assertThat(store.find(b, o.id())).isEmpty();
    assertThat(store.remove(a, o.id(), "dana")).isTrue();
    assertThat(store.remove(a, o.id(), "dana")).isFalse();
    assertThat(store.find(a, o.id())).hasValueSatisfying(x -> {
      assertThat(x.removedBy()).isEqualTo("dana");
      assertThat(x.removedAt()).isNotNull();
    });
  }

  @Test
  void aCitedPolicyDocumentCantBeRemovedAndASupersededChangeIsRetired() {
    var a = org();
    String chunk = ready(a, "p");
    var added = done(store.add(addition(a, chunk)));
    assertThat(policies.requestRemoval(a, doc(chunk), x -> false))
        .isEqualTo(new PolicyStore.Removal.Cited(List.of(added)));
    assertThat(policies.requestRemoval(a, doc(chunk))).isFalse();
    assertThat(policies.find(a, doc(chunk)).orElseThrow().status()).isEqualTo(PolicyDocument.Status.READY);
    assertThat(store.remove(a, added.id(), "dana")).isTrue();

    var tightened = done(store.tighten(tightening(a, 6, chunk), x -> false));
    var removed = policies.requestRemoval(a, doc(chunk), x -> x.id().equals(tightened.id()));
    assertThat(removed).isInstanceOf(PolicyStore.Removal.Removed.class);
    assertThat(((PolicyStore.Removal.Removed) removed).retired()).extracting(RequirementOverride::id)
        .containsExactly(tightened.id());
    assertThat(store.find(a, tightened.id()).orElseThrow().removedBy()).isEqualTo(RequirementOverride.SUPERSEDED);
    assertThat(policies.find(a, doc(chunk)).orElseThrow().status()).isEqualTo(PolicyDocument.Status.REMOVING);
    assertThat(policies.requestRemoval(a, doc(chunk), x -> false)).isInstanceOf(PolicyStore.Removal.NotFound.class);
  }

  @Test
  void atMostTwentyFiveAddedRequirementsPerChecklist() {
    var a = org();
    String chunk = ready(a, "p");
    for (int i = 0; i < RequirementStore.MAX_ADDED; i++) {
      done(store.add(addition(a, chunk)));
    }
    assertThat(store.add(addition(a, chunk))).isInstanceOf(Saved.TooMany.class);
  }

  @Test
  void theSnapshotHoldsPoliciesAndActiveChangesOfOneOrganizationAndPlugin() {
    var a = org();
    var b = org();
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
    assertThat(store.snapshot(a, "q")).isEqualTo(ReviewSnapshot.NONE);
  }

  // ---- a save and a removal of its document, interleaved on two connections ------------------------------------

  /** Waits until some statement of this database waits for a lock. */
  static void awaitLockWait() throws Exception {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    try (Connection c = owner()) {
      while (System.nanoTime() < until) {
        var rs = c.createStatement().executeQuery("select count(*) from pg_stat_activity "
            + "where datname = current_database() and wait_event_type = 'Lock'");
        rs.next();
        if (rs.getInt(1) > 0) {
          return;
        }
        Thread.sleep(20);
      }
    }
    throw new AssertionError("nothing waited for a lock");
  }

  /**
   * A save that holds the document FOR SHARE and has written its change (uncommitted, as PgRequirementStore does in
   * one transaction): the removal waits for it, then sees the change and refuses.
   */
  @Test
  void aRemovalWaitsForASaveInProgressAndThenRefuses() throws Exception {
    var a = org();
    String chunk = ready(a, "p");
    UUID id = UUID.randomUUID();
    try (Connection save = db.dataSource().getConnection()) {
      save.setAutoCommit(false);
      try (PreparedStatement ps = save.prepareStatement("select id from policy_documents where org_id = ? and id = ? "
          + "and plugin_id = 'p' and status = 'READY' for share")) {
        ps.setObject(1, a.value());
        ps.setObject(2, doc(chunk));
        assertThat(ps.executeQuery().next()).isTrue();
      }
      try (PreparedStatement ps = save.prepareStatement("insert into requirement_overrides (id, org_id, plugin_id, "
          + "kind, requirement_id, description, document_type, policy_document_id, policy_chunk_id, created_at) "
          + "values (?, ?, 'p', 'ADD', 'ORG-1', 'd', 'form', ?, ?, now())")) {
        ps.setObject(1, id);
        ps.setObject(2, a.value());
        ps.setObject(3, doc(chunk));
        ps.setString(4, chunk);
        ps.executeUpdate();
      }
      var removal = CompletableFuture.supplyAsync(() -> policies.requestRemoval(a, doc(chunk), x -> false));
      awaitLockWait();
      assertThat(removal).isNotDone();
      save.commit();
      var result = removal.get(10, TimeUnit.SECONDS);
      assertThat(result).isInstanceOf(PolicyStore.Removal.Cited.class);
      assertThat(((PolicyStore.Removal.Cited) result).citing()).extracting(RequirementOverride::id).containsExactly(id);
    }
    assertThat(policies.find(a, doc(chunk)).orElseThrow().status()).isEqualTo(PolicyDocument.Status.READY);
  }

  /**
   * A removal that holds the document FOR UPDATE and has marked it REMOVING (uncommitted): the save waits for it, reads
   * the document again and refuses; nothing is written.
   */
  @Test
  void aSaveWaitsForARemovalInProgressAndThenRefuses() throws Exception {
    var a = org();
    String chunk = ready(a, "p");
    try (Connection removal = db.dataSource().getConnection()) {
      removal.setAutoCommit(false);
      try (PreparedStatement ps = removal.prepareStatement("select id from policy_documents where org_id = ? "
          + "and id = ? for update")) {
        ps.setObject(1, a.value());
        ps.setObject(2, doc(chunk));
        assertThat(ps.executeQuery().next()).isTrue();
      }
      try (PreparedStatement ps = removal.prepareStatement("update policy_documents set status = 'REMOVING' "
          + "where org_id = ? and id = ?")) {
        ps.setObject(1, a.value());
        ps.setObject(2, doc(chunk));
        ps.executeUpdate();
      }
      var save = CompletableFuture.supplyAsync(() -> store.tighten(tightening(a, 6, chunk), x -> false));
      awaitLockWait();
      assertThat(save).isNotDone();
      removal.commit();
      assertThat(save.get(10, TimeUnit.SECONDS)).isInstanceOf(Saved.PassageUnusable.class);
    }
    assertThat(store.active(a, "p")).isEmpty();
  }
}
