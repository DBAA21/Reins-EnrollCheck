package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.enrollcheck.core.approval.ApprovalStore;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PacketRow;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A dismissal revising or withdrawing a waiting request on a real PostgreSQL: the row and its APPROVAL_REVISED or
 * APPROVAL_WITHDRAWN event are one transaction; when a decision and a revision race from the same version exactly one
 * wins; another organization can't move the row (TI-01).
 */
@Tag("integration")
class PgApprovalRevisionIT {

  static PostgreSQLContainer pg;
  static PgDatabase db;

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

  private record Seeded(OrgId org, UUID packet, String session) {}

  private Seeded packetOf(String name) {
    var orgs = new PgOrganizationStore(db.dataSource(), Clock.systemUTC());
    var data = new PgPacketData(db.dataSource());
    var org = orgs.create(name + " " + UUID.randomUUID()).orgId();
    UUID packet = UUID.randomUUID();
    data.save(new PacketRow(org, packet, "library-card", "NEEDS_APPROVAL", Instant.parse("2026-12-05T10:00:00Z"),
        "{}"));
    return new Seeded(org, packet, UUID.randomUUID().toString());
  }

  private static PendingApproval request(Seeded s) {
    var action = new Action(UUID.randomUUID().toString(), "reminder_email", "applicant", "- one\n- two",
        List.of("f1", "f2"), ActionStatus.PROPOSED, null);
    return PendingApproval.open(s.org(), s.session(), s.packet().toString(), "library-card", action,
        Instant.parse("2026-12-05T10:00:00Z"), ApprovalTiming.DEFAULT);
  }

  private static ApprovalStore.AuditEntry entry(PendingApproval r, EventType type) {
    return new ApprovalStore.AuditEntry("web", type, Map.of("actionId", r.actionId(), "user", "dana"),
        Instant.parse("2026-12-05T10:02:00Z"));
  }

  private static PendingApproval revised(PendingApproval r) {
    return r.revised(r.action().revised(List.of("f2"), "- two"));
  }

  @Test
  void aRevisionWritesTheRowAndItsEventTogetherAndKeepsTheRequestWaiting() {
    var store = new PgApprovalStore(db.dataSource());
    var data = new PgPacketData(db.dataSource());
    Seeded s = packetOf("Revise");
    var r = request(s);
    store.insert(List.of(r));

    var stored = store.transition(r, revised(r), entry(r, EventType.APPROVAL_REVISED)).orElseThrow();
    assertThat(stored.state()).isEqualTo(PendingApproval.State.OPEN);
    assertThat(stored.version()).isEqualTo(1);
    assertThat(stored.action().findingIds()).containsExactly("f2");
    assertThat(stored.action().draft()).isEqualTo("- two");
    assertThat(store.find(s.org(), r.actionId())).contains(stored);
    assertThat(store.unfinished()).contains(stored);
    assertThat(data.events(s.org(), s.session())).extracting(e -> e.eventType())
        .containsExactly(EventType.APPROVAL_REVISED);

    // Then every issue is gone: WITHDRAWN, with its event; no longer reloaded by the ApprovalActor.
    var withdrawn = store.transition(stored, stored.withdrawn("every issue it asked about was dismissed"),
        entry(stored, EventType.APPROVAL_WITHDRAWN)).orElseThrow();
    assertThat(withdrawn.state()).isEqualTo(PendingApproval.State.WITHDRAWN);
    assertThat(store.unfinished()).noneMatch(x -> x.actionId().equals(r.actionId()));
    assertThat(data.events(s.org(), s.session())).extracting(e -> e.eventType())
        .containsExactly(EventType.APPROVAL_REVISED, EventType.APPROVAL_WITHDRAWN);
  }

  @Test
  void aDecisionAndARevisionFromTheSameVersionNeverBothWin() throws Exception {
    var store = new PgApprovalStore(db.dataSource());
    var data = new PgPacketData(db.dataSource());
    for (int i = 0; i < 5; i++) {
      Seeded s = packetOf("Race " + i);
      var r = request(s);
      store.insert(List.of(r));
      var go = new CountDownLatch(1);
      CompletableFuture<Optional<PendingApproval>> decide = CompletableFuture.supplyAsync(() -> {
        await(go);
        return store.transition(r, r.decided(Decision.approved("sam"), Instant.parse("2026-12-05T10:03:00Z")),
            entry(r, EventType.APPROVAL_DECIDED));
      });
      CompletableFuture<Optional<PendingApproval>> revise = CompletableFuture.supplyAsync(() -> {
        await(go);
        return store.transition(r, revised(r), entry(r, EventType.APPROVAL_REVISED));
      });
      go.countDown();
      boolean decided = decide.get().isPresent();
      boolean revisedWon = revise.get().isPresent();
      assertThat(decided ^ revisedWon).as("exactly one wins").isTrue();
      assertThat(data.events(s.org(), s.session())).hasSize(1);
      var now = store.find(s.org(), r.actionId()).orElseThrow();
      assertThat(now.version()).isEqualTo(1);
      assertThat(now.state()).isEqualTo(decided ? PendingApproval.State.APPROVED : PendingApproval.State.OPEN);
    }
  }

  @Test
  void anotherOrganizationCanNotReviseOrWithdrawTheRequest() {
    var store = new PgApprovalStore(db.dataSource());
    var data = new PgPacketData(db.dataSource());
    Seeded s = packetOf("Owner");
    var r = request(s);
    store.insert(List.of(r));
    var asOther = new PendingApproval(OrgId.random(), r.actionId(), r.sessionId(), r.packetId(), r.pluginId(),
        r.action(), r.state(), r.createdAt(), 0, r.nextDueAt(), null, null, null, null, 0, null, r.version());

    assertThat(store.transition(asOther, revised(asOther), entry(asOther, EventType.APPROVAL_REVISED))).isEmpty();
    assertThat(store.transition(asOther, asOther.withdrawn("x"), entry(asOther, EventType.APPROVAL_WITHDRAWN)))
        .isEmpty();
    assertThat(store.find(s.org(), r.actionId())).contains(r);
    assertThat(data.events(s.org(), s.session())).isEmpty();
  }

  private static void await(CountDownLatch l) {
    try {
      l.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
