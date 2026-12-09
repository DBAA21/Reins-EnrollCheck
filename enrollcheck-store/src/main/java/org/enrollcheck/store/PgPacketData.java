package org.enrollcheck.store;

import com.fasterxml.jackson.core.type.TypeReference;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.store.AuditStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OutboxMessage;
import org.enrollcheck.core.store.OutboxStore;
import org.enrollcheck.core.store.PacketRow;
import org.enrollcheck.core.store.PacketStore;
import org.enrollcheck.core.store.ReviewStore;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.enrollcheck.core.util.Json;

/**
 * Packets, review runs, finding marks, the audit log and the outbox on PostgreSQL (V3). Every org-owned statement
 * filters by {@code org_id} (TI-01); the audit log is only ever inserted into (DS-02).
 */
public final class PgPacketData implements PacketStore, ReviewStore, AuditStore, OutboxStore {

  private final Jdbc jdbc;

  public PgPacketData(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

  // ---- PacketStore

  @Override
  public void save(PacketRow p) {
    int rows = jdbc.update("insert into packets (id, org_id, plugin_id, status, created_at, data) values (?, ?, ?, ?, ?, ?::jsonb) "
        + "on conflict (id) do update set status = excluded.status, data = excluded.data "
        + "where packets.org_id = excluded.org_id", ps -> {
          ps.setObject(1, p.packetId());
          ps.setObject(2, p.orgId().value());
          ps.setString(3, p.pluginId());
          ps.setString(4, p.status());
          ps.setTimestamp(5, Jdbc.ts(p.createdAt()));
          ps.setString(6, p.data());
        });
    if (rows == 0) {
      // The id belongs to another organization's packet: never overwrite it, and never pass silently (TI-01).
      throw new IllegalStateException("packet " + p.packetId() + " is not this organization's");
    }
  }

  @Override
  public Optional<PacketRow> find(OrgId orgId, UUID packetId) {
    return jdbc.queryOne("select * from packets where org_id = ? and id = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setObject(2, packetId);
    }, PgPacketData::packet);
  }

  @Override
  public List<PacketRow> packets(OrgId orgId) {
    return jdbc.query("select * from packets where org_id = ? order by created_at desc",
        ps -> ps.setObject(1, orgId.value()), PgPacketData::packet);
  }

  @Override
  public List<PacketRow> withStatus(List<String> statuses) {
    // DR-16: the startup sweeps across organizations skip one that is being deleted.
    return jdbc.query("select * from packets where status = any (?) and exists (select 1 from organizations o "
        + "where o.id = packets.org_id and o.lifecycle = 'ACTIVE')",
        ps -> ps.setArray(1, ps.getConnection().createArrayOf("text", statuses.toArray())), PgPacketData::packet);
  }

  private static PacketRow packet(ResultSet rs) throws SQLException {
    return new PacketRow(new OrgId(rs.getObject("org_id", UUID.class)), rs.getObject("id", UUID.class),
        rs.getString("plugin_id"), rs.getString("status"), Jdbc.instant(rs, "created_at"), rs.getString("data"));
  }

  // ---- ReviewStore

  @Override
  public void saveReport(OrgId orgId, UUID packetId, ReviewReport report) {
    jdbc.update("insert into review_runs (id, org_id, packet_id, status, finished_at, report) "
        + "values (?, ?, ?, ?, ?, ?::jsonb) on conflict (id) do nothing", ps -> {
          ps.setObject(1, UUID.fromString(report.sessionId()));
          ps.setObject(2, orgId.value());
          ps.setObject(3, packetId);
          ps.setString(4, report.status().name());
          ps.setTimestamp(5, Jdbc.ts(report.finishedAt()));
          ps.setString(6, json(report));
        });
  }

  @Override
  public Optional<ReviewReport> report(OrgId orgId, UUID packetId) {
    return jdbc.queryOne("select report from review_runs where org_id = ? and packet_id = ? "
        + "order by finished_at desc limit 1", ps -> {
          ps.setObject(1, orgId.value());
          ps.setObject(2, packetId);
        }, rs -> read(rs.getString(1), ReviewReport.class));
  }

  @Override
  public void addMark(OrgId orgId, UUID packetId, Mark m) {
    try {
      insertMark(orgId, packetId, m);
    } catch (StoreUnavailableException e) {
      if (Jdbc.violated(e, "finding_marks_once")) {
        // Another instance marked the same finding first (V4).
        throw new IllegalStateException("finding " + m.findingId() + " is already marked " + m.kind());
      }
      throw e;
    }
  }

  /** One transaction: a mark already there (V4's finding_marks_once) rolls back every mark of the list. */
  @Override
  public void addMarks(OrgId orgId, UUID packetId, List<Mark> marks) {
    // Ids drawn once, so a retry after a commit whose answer was lost finds its own rows (like append).
    List<UUID> ids = marks.stream().map(m -> UUID.randomUUID()).toList();
    try {
      jdbc.withRetry(c -> Pg.inTransaction(c, conn -> {
        try (var ps = conn.prepareStatement(INSERT_MARK)) {
          for (int i = 0; i < marks.size(); i++) {
            bindMark(ps, ids.get(i), orgId, packetId, marks.get(i));
            ps.executeUpdate();
          }
        }
        return null;
      }));
    } catch (StoreUnavailableException e) {
      if (Jdbc.violated(e, "finding_marks_once")) {
        throw new IllegalStateException("a finding of the list is already marked");
      }
      throw e;
    }
  }

  private static final String INSERT_MARK = "insert into finding_marks (id, org_id, packet_id, kind, finding_id, "
      + "user_name, marked_at, reason) values (?, ?, ?, ?, ?, ?, ?, ?) on conflict (id) do nothing";

  private static void bindMark(java.sql.PreparedStatement ps, UUID id, OrgId orgId, UUID packetId, Mark m)
      throws SQLException {
    ps.setObject(1, id);
    ps.setObject(2, orgId.value());
    ps.setObject(3, packetId);
    ps.setString(4, m.kind());
    ps.setString(5, m.findingId());
    ps.setString(6, m.user());
    ps.setTimestamp(7, Jdbc.ts(m.at()));
    ps.setString(8, m.reason());
  }

  private void insertMark(OrgId orgId, UUID packetId, Mark m) {
    UUID id = UUID.randomUUID();
    jdbc.update("insert into finding_marks (id, org_id, packet_id, kind, finding_id, user_name, marked_at, reason) "
        + "values (?, ?, ?, ?, ?, ?, ?, ?) on conflict (id) do nothing", ps -> {
          ps.setObject(1, id);
          ps.setObject(2, orgId.value());
          ps.setObject(3, packetId);
          ps.setString(4, m.kind());
          ps.setString(5, m.findingId());
          ps.setString(6, m.user());
          ps.setTimestamp(7, Jdbc.ts(m.at()));
          ps.setString(8, m.reason());
        });
  }

  @Override
  public List<Mark> marks(OrgId orgId, UUID packetId) {
    return jdbc.query("select kind, finding_id, user_name, marked_at, reason from finding_marks "
        + "where org_id = ? and packet_id = ? order by marked_at", ps -> {
          ps.setObject(1, orgId.value());
          ps.setObject(2, packetId);
        }, rs -> new Mark(rs.getString("kind"), rs.getString("finding_id"), rs.getString("user_name"),
            Jdbc.instant(rs, "marked_at"), rs.getString("reason")));
  }

  // ---- AuditStore

  @Override
  public void append(OrgId orgId, TrajectoryEvent e) {
    // One id for every attempt: when a retry follows an insert that did commit (the connection dropped after it),
    // the second insert finds its own row and does nothing, instead of failing on the seq (NFR-04).
    UUID id = UUID.randomUUID();
    jdbc.update("insert into audit_events (id, org_id, session_id, seq, occurred_at, actor, event_type, payload, "
        + "latency_ms, input_tokens, output_tokens) values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?) "
        + "on conflict (id) do nothing", ps -> bind(ps, id, orgId, e));
  }

  @Override
  public TrajectoryEvent appendNext(OrgId orgId, String sessionId, String actor, EventType type,
      Map<String, Object> payload, Instant at) {
    // The next seq is read, then written; a concurrent mark that took the same seq in between makes the unique
    // constraint fail, and the insert is tried again with the following one.
    for (int attempt = 0; ; attempt++) {
      try {
        long seq = jdbc.queryOne("select coalesce(max(seq), 0) + 1 from audit_events where org_id = ? "
            + "and session_id = ?", ps -> {
              ps.setObject(1, orgId.value());
              ps.setObject(2, UUID.fromString(sessionId));
            }, rs -> rs.getLong(1)).orElse(1L);
        var e = new TrajectoryEvent(sessionId, seq, at, actor, type, payload, null, null, null);
        append(orgId, e);
        return e;
      } catch (StoreUnavailableException ex) {
        if (attempt >= 4 || !Jdbc.uniqueViolation(ex)) {
          throw ex;
        }
      }
    }
  }

  @Override
  public String location(OrgId orgId, String sessionId) {
    return "audit:" + sessionId;
  }

  @Override
  public List<TrajectoryEvent> events(OrgId orgId, String sessionId) {
    UUID session;
    try {
      session = UUID.fromString(sessionId);
    } catch (IllegalArgumentException notOurs) {
      return List.of();
    }
    return jdbc.query("select * from audit_events where org_id = ? and session_id = ? order by seq", ps -> {
      ps.setObject(1, orgId.value());
      ps.setObject(2, session);
    }, rs -> new TrajectoryEvent(rs.getObject("session_id", UUID.class).toString(), rs.getLong("seq"),
        Jdbc.instant(rs, "occurred_at"), rs.getString("actor"), EventType.valueOf(rs.getString("event_type")),
        read(rs.getString("payload"), new TypeReference<Map<String, Object>>() {}), longOrNull(rs, "latency_ms"),
        longOrNull(rs, "input_tokens"), longOrNull(rs, "output_tokens")));
  }

  static final String INSERT_EVENT = "insert into audit_events (id, org_id, session_id, seq, occurred_at, actor, "
      + "event_type, payload, latency_ms, input_tokens, output_tokens) values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)";

  static void bind(java.sql.PreparedStatement ps, UUID id, OrgId orgId, TrajectoryEvent e)
      throws SQLException {
    ps.setObject(1, id);
    ps.setObject(2, orgId.value());
    ps.setObject(3, UUID.fromString(e.sessionId()));
    ps.setLong(4, e.seq());
    ps.setTimestamp(5, Jdbc.ts(e.timestamp()));
    ps.setString(6, e.actor());
    ps.setString(7, e.eventType().name());
    ps.setString(8, json(e.payload()));
    setLong(ps, 9, e.latencyMs());
    setLong(ps, 10, e.inputTokens());
    setLong(ps, 11, e.outputTokens());
  }

  // ---- OutboxStore

  @Override
  public void add(OutboxMessage m) {
    try {
      jdbc.update("insert into outbox_messages (id, org_id, session_id, packet_id, action_id, action_type, "
          + "recipient_role, body, approved_by, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
          // A retry of this same message (same id) after it committed is a no-op; another message for the same
          // action still fails on outbox_messages_action.
          + "on conflict (id) do nothing", ps -> {
            ps.setObject(1, m.id());
            ps.setObject(2, m.orgId().value());
            ps.setString(3, m.sessionId());
            ps.setString(4, m.packetId());
            ps.setString(5, m.actionId());
            ps.setString(6, m.actionType());
            ps.setString(7, m.recipientRole());
            ps.setString(8, m.body());
            ps.setString(9, m.approvedBy());
            ps.setTimestamp(10, Jdbc.ts(m.createdAt()));
          });
    } catch (StoreUnavailableException e) {
      if (Jdbc.uniqueViolation(e)) {
        throw new IllegalStateException("action " + m.actionId() + " is already in the outbox");
      }
      throw e;
    }
  }

  @Override
  public Optional<OutboxMessage> find(OrgId orgId, String actionId) {
    return jdbc.queryOne("select * from outbox_messages where org_id = ? and action_id = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setString(2, actionId);
    }, PgPacketData::outboxMessage);
  }

  @Override
  public List<OutboxMessage> messages(OrgId orgId) {
    return jdbc.query("select * from outbox_messages where org_id = ? order by created_at desc",
        ps -> ps.setObject(1, orgId.value()), PgPacketData::outboxMessage);
  }

  private static OutboxMessage outboxMessage(java.sql.ResultSet rs) throws SQLException {
    return new OutboxMessage(rs.getObject("id", UUID.class),
        new OrgId(rs.getObject("org_id", UUID.class)), rs.getString("session_id"), rs.getString("packet_id"),
        rs.getString("action_id"), rs.getString("action_type"), rs.getString("recipient_role"),
        rs.getString("body"), rs.getString("approved_by"), Jdbc.instant(rs, "created_at"));
  }

  // ---- JSON helpers

  private static String json(Object value) {
    try {
      return Json.mapper().writeValueAsString(value);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static <T> T read(String json, Class<T> type) {
    try {
      return Json.mapper().readValue(json, type);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static <T> T read(String json, TypeReference<T> type) {
    try {
      return Json.mapper().readValue(json, type);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Long longOrNull(ResultSet rs, String column) throws SQLException {
    long v = rs.getLong(column);
    return rs.wasNull() ? null : v;
  }

  private static void setLong(java.sql.PreparedStatement ps, int i, Long v) throws SQLException {
    if (v == null) {
      ps.setNull(i, Types.BIGINT);
    } else {
      ps.setLong(i, v);
    }
  }
}
