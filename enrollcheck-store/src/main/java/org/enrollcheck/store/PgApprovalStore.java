package org.enrollcheck.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.approval.ApprovalStore;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.enrollcheck.core.util.Json;

/**
 * Approval requests on PostgreSQL (V5, DR-11). {@link #transition} changes a row and inserts its audit event in ONE
 * transaction on the same pool as the audit log: both or neither (owner decision, review finding 2). Every org-owned
 * read names the organization; {@link #unfinished()} is the ApprovalActor's reload and reads every organization's.
 */
public final class PgApprovalStore implements ApprovalStore {

  private static final String COLUMNS = "id, org_id, session_id, packet_id, plugin_id, action, state, "
      + "created_at, reminders, next_due_at, decided_by, decided_by_id, decided_at, reason, attempts, outbox_ref, "
      + "version";

  private final DataSource ds;
  private final Jdbc jdbc;

  public PgApprovalStore(DataSource ds) {
    this.ds = ds;
    this.jdbc = new Jdbc(ds);
  }

  @Override
  public void insert(List<PendingApproval> rows) {
    if (rows.isEmpty()) {
      return;
    }
    jdbc.withRetry(c -> inTransaction(c, conn -> {
      for (PendingApproval r : rows) {
        int added;
        try (PreparedStatement ps = c.prepareStatement("insert into approval_requests (" + COLUMNS + ") values "
            + "(?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict (id) do nothing")) {
          bindRow(ps, r, r.version());
          added = ps.executeUpdate();
        }
        if (added == 0) {
          // A retried insert of the same session's rows is fine; another session's claim on the id is not.
          try (PreparedStatement ps = c.prepareStatement(
              "select org_id, session_id from approval_requests where id = ?")) {
            ps.setObject(1, UUID.fromString(r.actionId()));
            try (ResultSet rs = ps.executeQuery()) {
              rs.next();
              if (!rs.getObject("org_id", UUID.class).equals(r.orgId().value())
                  || !rs.getObject("session_id", UUID.class).toString().equals(r.sessionId())) {
                throw new IllegalStateException("action " + r.actionId() + " is already stored for another session");
              }
            }
          }
        }
      }
      return null;
    }));
  }

  @Override
  public Optional<PendingApproval> find(OrgId orgId, String actionId) {
    Optional<UUID> id = uuid(actionId);
    if (id.isEmpty()) {
      return Optional.empty();
    }
    return jdbc.queryOne("select " + COLUMNS + " from approval_requests where org_id = ? and id = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setObject(2, id.get());
    }, PgApprovalStore::row);
  }

  @Override
  public List<PendingApproval> forPacket(OrgId orgId, String packetId) {
    Optional<UUID> id = uuid(packetId);
    if (id.isEmpty()) {
      return List.of();
    }
    return jdbc.query("select " + COLUMNS + " from approval_requests where org_id = ? and packet_id = ? "
        + "order by created_at, id", ps -> {
          ps.setObject(1, orgId.value());
          ps.setObject(2, id.get());
        }, PgApprovalStore::row);
  }

  @Override
  public List<PendingApproval> forOrganization(OrgId orgId) {
    return jdbc.query("select " + COLUMNS + " from approval_requests where org_id = ? order by created_at, id",
        ps -> ps.setObject(1, orgId.value()), PgApprovalStore::row);
  }

  @Override
  public List<PendingApproval> unfinished() {
    // DR-16: requests of an organization that is being deleted are not reloaded (no timers, no runs).
    return jdbc.query("select " + COLUMNS + " from approval_requests where state in ('OPEN', 'ESCALATED', 'APPROVED') "
        + "and exists (select 1 from organizations o where o.id = approval_requests.org_id and o.lifecycle = 'ACTIVE') "
        + "order by created_at", ps -> { }, PgApprovalStore::row);
  }

  @Override
  public Optional<PendingApproval> transition(PendingApproval expected, PendingApproval next, AuditEntry event) {
    if (!next.orgId().equals(expected.orgId()) || !next.actionId().equals(expected.actionId())) {
      return Optional.empty();
    }
    // A concurrent mark may take the audit seq this transaction picked; the whole transaction is then tried again.
    for (int attempt = 0; ; attempt++) {
      try {
        return once(expected, next, event);
      } catch (StoreUnavailableException e) {
        if (attempt >= 4 || !Jdbc.violated(e, "audit_events_seq")) {
          throw e;
        }
      }
    }
  }

  private Optional<PendingApproval> once(PendingApproval expected, PendingApproval next, AuditEntry event) {
    UUID eventId = UUID.randomUUID();
    long newVersion = expected.version() + 1;
    boolean[] committing = {false};
    try {
      return jdbc.withRetry(c -> {
        committing[0] = false;
        c.setAutoCommit(false);
        try {
          Optional<PendingApproval> current;
          try (PreparedStatement ps = c.prepareStatement("select " + COLUMNS + " from approval_requests "
              + "where org_id = ? and id = ? for update")) {
            ps.setObject(1, expected.orgId().value());
            ps.setObject(2, UUID.fromString(expected.actionId()));
            try (ResultSet rs = ps.executeQuery()) {
              current = rs.next() ? Optional.of(row(rs)) : Optional.empty();
            }
          }
          if (current.isEmpty()) {
            c.rollback();
            return Optional.<PendingApproval>empty();
          }
          if (current.get().version() != expected.version()) {
            c.rollback();
            // A retry after a commit whose answer was lost finds its own write: answer it as written.
            return sameWrite(current.get(), next, newVersion) ? current : Optional.<PendingApproval>empty();
          }
          if (event != null) {
            long seq;
            try (PreparedStatement ps = c.prepareStatement("select coalesce(max(seq), 0) + 1 from audit_events "
                + "where org_id = ? and session_id = ?")) {
              ps.setObject(1, expected.orgId().value());
              ps.setObject(2, UUID.fromString(expected.sessionId()));
              try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                seq = rs.getLong(1);
              }
            }
            var e = new TrajectoryEvent(expected.sessionId(), seq, event.at(), event.actor(), event.type(),
                event.payload(), null, null, null);
            try (PreparedStatement ps = c.prepareStatement(PgPacketData.INSERT_EVENT)) {
              PgPacketData.bind(ps, eventId, expected.orgId(), e);
              ps.executeUpdate();
            }
          }
          try (PreparedStatement ps = c.prepareStatement("update approval_requests set state = ?, action = ?::jsonb, "
              + "reminders = ?, next_due_at = ?, decided_by = ?, decided_by_id = ?, decided_at = ?, reason = ?, "
              + "attempts = ?, outbox_ref = ?, version = ? where org_id = ? and id = ? and version = ?")) {
            ps.setString(1, next.state().name());
            ps.setString(2, json(next.action()));
            ps.setInt(3, next.reminders());
            ps.setTimestamp(4, Jdbc.ts(next.nextDueAt()));
            ps.setString(5, next.decidedBy());
            ps.setString(6, next.decidedById());
            ps.setTimestamp(7, Jdbc.ts(next.decidedAt()));
            ps.setString(8, next.reason());
            ps.setInt(9, next.attempts());
            ps.setString(10, next.outboxRef());
            ps.setLong(11, newVersion);
            ps.setObject(12, expected.orgId().value());
            ps.setObject(13, UUID.fromString(expected.actionId()));
            ps.setLong(14, expected.version());
            ps.executeUpdate();
          }
          committing[0] = true;
          c.commit();
          return Optional.of(withVersion(next, newVersion));
        } catch (SQLException | RuntimeException e) {
          if (!committing[0]) {
            try {
              c.rollback();
            } catch (SQLException ignored) {
              // the connection is gone; the server rolls the transaction back
            }
          }
          throw e;
        } finally {
          try {
            c.setAutoCommit(true);
          } catch (SQLException ignored) {
            // a broken connection is dropped by the pool
          }
        }
      });
    } catch (StoreUnavailableException e) {
      if (committing[0]) {
        // The commit was sent but its answer never came, and retries could not tell: it may have landed.
        throw new OutcomeUnknownException("approval request " + expected.actionId() + ": commit outcome unknown", e);
      }
      throw e;
    }
  }

  /** The stored row is exactly what this transition writes (its own earlier, committed attempt). */
  private static boolean sameWrite(PendingApproval stored, PendingApproval next, long newVersion) {
    return stored.version() == newVersion && withVersion(next, newVersion).equals(stored);
  }

  private static PendingApproval withVersion(PendingApproval r, long version) {
    return new PendingApproval(r.orgId(), r.actionId(), r.sessionId(), r.packetId(), r.pluginId(), r.action(),
        r.state(), r.createdAt(), r.reminders(), r.nextDueAt(), r.decidedBy(), r.decidedById(), r.decidedAt(),
        r.reason(), r.attempts(), r.outboxRef(), version);
  }

  private static <T> T inTransaction(Connection c, Jdbc.Work<T> work) throws SQLException {
    c.setAutoCommit(false);
    try {
      T out = work.run(c);
      c.commit();
      return out;
    } catch (SQLException | RuntimeException e) {
      try {
        c.rollback();
      } catch (SQLException ignored) {
        // the server rolls back a broken connection's transaction
      }
      throw e;
    } finally {
      try {
        c.setAutoCommit(true);
      } catch (SQLException ignored) {
        // dropped by the pool
      }
    }
  }

  private static void bindRow(PreparedStatement ps, PendingApproval r, long version) throws SQLException {
    ps.setObject(1, UUID.fromString(r.actionId()));
    ps.setObject(2, r.orgId().value());
    ps.setObject(3, UUID.fromString(r.sessionId()));
    ps.setObject(4, UUID.fromString(r.packetId()));
    ps.setString(5, r.pluginId());
    ps.setString(6, json(r.action()));
    ps.setString(7, r.state().name());
    ps.setTimestamp(8, Jdbc.ts(r.createdAt()));
    ps.setInt(9, r.reminders());
    ps.setTimestamp(10, Jdbc.ts(r.nextDueAt()));
    ps.setString(11, r.decidedBy());
    ps.setString(12, r.decidedById());
    ps.setTimestamp(13, Jdbc.ts(r.decidedAt()));
    ps.setString(14, r.reason());
    ps.setInt(15, r.attempts());
    ps.setString(16, r.outboxRef());
    ps.setLong(17, version);
  }

  private static PendingApproval row(ResultSet rs) throws SQLException {
    Action action;
    try {
      action = Json.mapper().readValue(rs.getString("action"), Action.class);
    } catch (JsonProcessingException e) {
      throw new SQLException("unreadable action of approval request " + rs.getObject("id"), e);
    }
    return new PendingApproval(new OrgId(rs.getObject("org_id", UUID.class)),
        rs.getObject("id", UUID.class).toString(), rs.getObject("session_id", UUID.class).toString(),
        rs.getObject("packet_id", UUID.class).toString(), rs.getString("plugin_id"), action,
        PendingApproval.State.valueOf(rs.getString("state")), Jdbc.instant(rs, "created_at"), rs.getInt("reminders"),
        Jdbc.instant(rs, "next_due_at"), rs.getString("decided_by"), rs.getString("decided_by_id"),
        Jdbc.instant(rs, "decided_at"), rs.getString("reason"), rs.getInt("attempts"), rs.getString("outbox_ref"),
        rs.getLong("version"));
  }

  private static String json(Object value) {
    try {
      return Json.mapper().writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Optional<UUID> uuid(String id) {
    try {
      return Optional.of(UUID.fromString(id));
    } catch (IllegalArgumentException | NullPointerException e) {
      return Optional.empty();
    }
  }
}
