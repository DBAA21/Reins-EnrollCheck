package org.enrollcheck.store;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import javax.sql.DataSource;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.knowledge.PassageScope;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.RequirementOverride;
import org.enrollcheck.core.store.RequirementStore;
import org.enrollcheck.core.store.ReviewSnapshot;

/**
 * An organization's requirement changes on PostgreSQL (V11). Every statement filters by {@code org_id} (TI-01). A save
 * runs in one transaction: a per-organization-and-plugin advisory lock (ORG-n numbering, the cap, one value per
 * check), the cited document read {@code FOR SHARE} while READY (a concurrent removal, which takes it {@code FOR
 * UPDATE}, waits or wins), the passage check and the insert.
 */
public final class PgRequirementStore implements RequirementStore {

  private final Jdbc jdbc;
  private final Clock clock;

  public PgRequirementStore(DataSource ds, Clock clock) {
    this.jdbc = new Jdbc(ds);
    this.clock = clock;
  }

  public PgRequirementStore(DataSource ds) {
    this(ds, Clock.systemUTC());
  }

  @Override
  public List<RequirementOverride> active(OrgId orgId, String pluginId) {
    return jdbc.query("select * from requirement_overrides where org_id = ? and plugin_id = ? and removed_at is null "
        + "order by created_at, id", ps -> {
          ps.setObject(1, orgId.value());
          ps.setString(2, pluginId);
        }, PgRequirementStore::row);
  }

  @Override
  public Optional<RequirementOverride> find(OrgId orgId, UUID id) {
    return jdbc.queryOne("select * from requirement_overrides where org_id = ? and id = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setObject(2, id);
    }, PgRequirementStore::row);
  }

  @Override
  public Saved add(NewAddition a) {
    return jdbc.withRetry(c -> Pg.inTransaction(c, conn -> {
      lock(conn, a.orgId(), a.pluginId());
      var doc = usable(conn, a.orgId(), a.pluginId(), a.policyChunkId());
      if (doc.isEmpty()) {
        return new Saved.PassageUnusable();
      }
      long active;
      int highest;
      try (PreparedStatement ps = conn.prepareStatement("select count(*) filter (where removed_at is null), "
          + "coalesce(max(substring(requirement_id from 5)::int), 0) from requirement_overrides "
          + "where org_id = ? and plugin_id = ? and kind = 'ADD'")) {
        ps.setObject(1, a.orgId().value());
        ps.setString(2, a.pluginId());
        try (ResultSet rs = ps.executeQuery()) {
          rs.next();
          active = rs.getLong(1);
          highest = rs.getInt(2);
        }
      }
      if (active >= MAX_ADDED) {
        return new Saved.TooMany();
      }
      var row = new RequirementOverride(UUID.randomUUID(), a.orgId(), a.pluginId(), RequirementOverride.Kind.ADD,
          OrgRequirements.orgId(highest + 1), null, null, null, null, null, null, null, a.description(),
          a.documentType(), doc.get(), a.policyChunkId(), now(clock), a.createdBy(), null, null);
      insert(conn, row);
      return new Saved.Done(row);
    }));
  }

  @Override
  public Saved tighten(NewTightening t, Predicate<RequirementOverride> superseded) {
    return jdbc.withRetry(c -> Pg.inTransaction(c, conn -> {
      lock(conn, t.orgId(), t.pluginId());
      var doc = usable(conn, t.orgId(), t.pluginId(), t.policyChunkId());
      if (doc.isEmpty()) {
        return new Saved.PassageUnusable();
      }
      List<RequirementOverride> same = new ArrayList<>();
      try (PreparedStatement ps = conn.prepareStatement("select * from requirement_overrides where org_id = ? "
          + "and plugin_id = ? and kind = 'TIGHTEN' and removed_at is null and requirement_id = ? and check_kind = ? "
          + "and check_field = ? for update")) {
        ps.setObject(1, t.orgId().value());
        ps.setString(2, t.pluginId());
        ps.setString(3, t.requirementId());
        ps.setString(4, t.checkKind());
        ps.setString(5, t.checkField());
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            same.add(row(rs));
          }
        }
      }
      if (same.stream().anyMatch(o -> !superseded.test(o))) {
        return new Saved.AlreadyTightened();
      }
      retire(conn, same, clock);
      var row = new RequirementOverride(UUID.randomUUID(), t.orgId(), t.pluginId(), RequirementOverride.Kind.TIGHTEN,
          t.requirementId(), t.checkKind(), t.checkField(), t.pluginUnit(), t.unit(), t.checkIndex(), t.value(),
          t.pluginValue(), null, null, doc.get(), t.policyChunkId(), now(clock), t.createdBy(), null, null);
      insert(conn, row);
      return new Saved.Done(row);
    }));
  }

  @Override
  public boolean remove(OrgId orgId, UUID id, String removedBy) {
    return jdbc.update("update requirement_overrides set removed_at = ?, removed_by = ? "
        + "where org_id = ? and id = ? and removed_at is null", ps -> {
          ps.setTimestamp(1, Jdbc.ts(now(clock)));
          ps.setString(2, removedBy == null ? "unknown" : removedBy);
          ps.setObject(3, orgId.value());
          ps.setObject(4, id);
        }) == 1;
  }

  @Override
  public ReviewSnapshot snapshot(OrgId orgId, String pluginId) {
    return jdbc.withRetry(c -> {
      int isolation = c.getTransactionIsolation();
      c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
      try {
        return Pg.inTransaction(c, conn -> {
          List<Passage> passages = new ArrayList<>();
          try (PreparedStatement ps = conn.prepareStatement("select p.chunk_id, p.section, p.text, p.source "
              + "from policy_passages p join policy_documents d on d.org_id = p.org_id and d.id = p.document_id "
              + "where p.org_id = ? and d.plugin_id = ? and d.status = 'READY' order by d.uploaded_at, d.id, p.seq")) {
            ps.setObject(1, orgId.value());
            ps.setString(2, pluginId);
            try (ResultSet rs = ps.executeQuery()) {
              while (rs.next()) {
                passages.add(new Passage(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
              }
            }
          }
          List<RequirementOverride> active = new ArrayList<>();
          try (PreparedStatement ps = conn.prepareStatement("select * from requirement_overrides where org_id = ? "
              + "and plugin_id = ? and removed_at is null order by created_at, id")) {
            ps.setObject(1, orgId.value());
            ps.setString(2, pluginId);
            try (ResultSet rs = ps.executeQuery()) {
              while (rs.next()) {
                active.add(row(rs));
              }
            }
          }
          return new ReviewSnapshot(OrgKnowledge.of(orgId, pluginId, passages),
              RequirementStore.changes(orgId, pluginId, active));
        });
      } finally {
        try {
          c.setTransactionIsolation(isolation);
        } catch (SQLException ignored) {
          // dropped by the pool
        }
      }
    });
  }

  /** PostgreSQL keeps microseconds: a returned row equals the stored one on every platform. */
  static java.time.Instant now(Clock clock) {
    return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
  }

  /** Serializes the changes of one organization and plugin: numbering, the cap and one value per check. */
  private static void lock(Connection c, OrgId orgId, String pluginId) throws SQLException {
    try (PreparedStatement ps = c.prepareStatement("select pg_advisory_xact_lock(hashtextextended(?, 0))")) {
      ps.setString(1, "requirement_overrides|" + orgId + "|" + pluginId);
      ps.execute();
    }
  }

  /**
   * The cited document, when the citation is a passage of the organization's READY policy document of the plugin.
   * The document row is held FOR SHARE until the transaction ends; a removal that got there first is waited for, and
   * its status is read again afterwards (then not READY).
   */
  private static Optional<UUID> usable(Connection c, OrgId orgId, String pluginId, String chunkId)
      throws SQLException {
    if (!PassageScope.isPolicy(chunkId)) {
      return Optional.empty();
    }
    UUID doc;
    try {
      doc = UUID.fromString(PassageScope.documentIdOf(chunkId));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    try (PreparedStatement ps = c.prepareStatement("select id from policy_documents where org_id = ? and id = ? "
        + "and plugin_id = ? and status = 'READY' for share")) {
      ps.setObject(1, orgId.value());
      ps.setObject(2, doc);
      ps.setString(3, pluginId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
      }
    }
    try (PreparedStatement ps = c.prepareStatement("select 1 from policy_passages where org_id = ? "
        + "and document_id = ? and chunk_id = ?")) {
      ps.setObject(1, orgId.value());
      ps.setObject(2, doc);
      ps.setString(3, chunkId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(doc) : Optional.empty();
      }
    }
  }

  private static void insert(Connection c, RequirementOverride o) throws SQLException {
    try (PreparedStatement ps = c.prepareStatement("insert into requirement_overrides (id, org_id, plugin_id, kind, "
        + "requirement_id, check_kind, check_field, plugin_unit, unit, check_index, value, plugin_value, description, "
        + "document_type, policy_document_id, policy_chunk_id, created_at, created_by) "
        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setObject(1, o.id());
      ps.setObject(2, o.orgId().value());
      ps.setString(3, o.pluginId());
      ps.setString(4, o.kind().name());
      ps.setString(5, o.requirementId());
      ps.setString(6, o.checkKind());
      ps.setString(7, o.checkField());
      ps.setString(8, o.pluginUnit());
      ps.setString(9, o.unit());
      ps.setObject(10, o.checkIndex());
      ps.setObject(11, o.value());
      ps.setObject(12, o.pluginValue());
      ps.setString(13, o.description());
      ps.setString(14, o.documentType());
      ps.setObject(15, o.policyDocumentId());
      ps.setString(16, o.policyChunkId());
      ps.setTimestamp(17, Jdbc.ts(o.createdAt()));
      ps.setString(18, o.createdBy());
      ps.executeUpdate();
    }
  }

  /** Retires changes that no longer apply, in the caller's transaction. */
  static List<RequirementOverride> retire(Connection c, List<RequirementOverride> rows, Clock clock)
      throws SQLException {
    List<RequirementOverride> out = new ArrayList<>();
    var now = now(clock);
    for (var o : rows) {
      try (PreparedStatement ps = c.prepareStatement("update requirement_overrides set removed_at = ?, removed_by = ? "
          + "where org_id = ? and id = ? and removed_at is null")) {
        ps.setTimestamp(1, Jdbc.ts(now));
        ps.setString(2, RequirementOverride.SUPERSEDED);
        ps.setObject(3, o.orgId().value());
        ps.setObject(4, o.id());
        ps.executeUpdate();
      }
      out.add(new RequirementOverride(o.id(), o.orgId(), o.pluginId(), o.kind(), o.requirementId(), o.checkKind(),
          o.checkField(), o.pluginUnit(), o.unit(), o.checkIndex(), o.value(), o.pluginValue(), o.description(),
          o.documentType(), o.policyDocumentId(), o.policyChunkId(), o.createdAt(), o.createdBy(), now,
          RequirementOverride.SUPERSEDED));
    }
    return out;
  }

  static RequirementOverride row(ResultSet rs) throws SQLException {
    return new RequirementOverride(rs.getObject("id", UUID.class), new OrgId(rs.getObject("org_id", UUID.class)),
        rs.getString("plugin_id"), RequirementOverride.Kind.valueOf(rs.getString("kind")),
        rs.getString("requirement_id"), rs.getString("check_kind"), rs.getString("check_field"),
        rs.getString("plugin_unit"), rs.getString("unit"), (Integer) rs.getObject("check_index"),
        (Long) rs.getObject("value"), (Long) rs.getObject("plugin_value"), rs.getString("description"),
        rs.getString("document_type"), rs.getObject("policy_document_id", UUID.class),
        rs.getString("policy_chunk_id"), Jdbc.instant(rs, "created_at"), rs.getString("created_by"),
        Jdbc.instant(rs, "removed_at"), rs.getString("removed_by"));
  }
}
