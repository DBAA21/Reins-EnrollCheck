package org.enrollcheck.core.approval;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.enrollcheck.core.store.AuditStore;
import org.enrollcheck.core.store.OrgId;

/**
 * Approval requests in memory, for unit tests and the CLI. A transition and its audit event are written under one
 * lock, so they are atomic as in PostgreSQL: the event is appended first, and the row is replaced only once the
 * append succeeded.
 */
public final class InMemoryApprovalStore implements ApprovalStore {

  private record Key(OrgId orgId, String actionId) {}

  private final AuditStore audit;
  private final Map<Key, PendingApproval> rows = new HashMap<>();

  /** {@code audit}: the audit log the transitions' events go to (the same one the sessions write). */
  public InMemoryApprovalStore(AuditStore audit) {
    this.audit = audit;
  }

  @Override
  public synchronized void insert(List<PendingApproval> batch) {
    for (PendingApproval r : batch) {
      for (var e : rows.entrySet()) {
        if (e.getKey().actionId().equals(r.actionId())
            && (!e.getKey().orgId().equals(r.orgId()) || !e.getValue().sessionId().equals(r.sessionId()))) {
          throw new IllegalStateException("action " + r.actionId() + " is already stored for another session");
        }
      }
    }
    for (PendingApproval r : batch) {
      rows.putIfAbsent(new Key(r.orgId(), r.actionId()), r);
    }
  }

  @Override
  public synchronized Optional<PendingApproval> find(OrgId orgId, String actionId) {
    return Optional.ofNullable(rows.get(new Key(orgId, actionId)));
  }

  @Override
  public synchronized List<PendingApproval> forPacket(OrgId orgId, String packetId) {
    return rows.values().stream().filter(r -> r.orgId().equals(orgId) && r.packetId().equals(packetId))
        .sorted(java.util.Comparator.comparing(PendingApproval::createdAt)).toList();
  }

  @Override
  public synchronized List<PendingApproval> forOrganization(OrgId orgId) {
    return rows.values().stream().filter(r -> r.orgId().equals(orgId))
        .sorted(java.util.Comparator.comparing(PendingApproval::createdAt)).toList();
  }

  @Override
  public synchronized List<PendingApproval> unfinished() {
    return rows.values().stream().filter(r -> r.state().unfinished()).toList();
  }

  @Override
  public synchronized Optional<PendingApproval> transition(PendingApproval expected, PendingApproval next,
      AuditEntry event) {
    var key = new Key(expected.orgId(), expected.actionId());
    PendingApproval current = rows.get(key);
    if (current == null || current.version() != expected.version()
        || !next.orgId().equals(expected.orgId()) || !next.actionId().equals(expected.actionId())) {
      return Optional.empty();
    }
    if (event != null) {
      audit.appendNext(expected.orgId(), expected.sessionId(), event.actor(), event.type(), event.payload(),
          event.at());
    }
    PendingApproval stored = new PendingApproval(next.orgId(), next.actionId(), next.sessionId(), next.packetId(),
        next.pluginId(), next.action(), next.state(), next.createdAt(), next.reminders(), next.nextDueAt(),
        next.decidedBy(), next.decidedById(), next.decidedAt(), next.reason(), next.attempts(), next.outboxRef(),
        current.version() + 1);
    rows.put(key, stored);
    return Optional.of(stored);
  }

  /** For tests: puts a row as it is, replacing any (a crash point to start from). */
  public synchronized void put(PendingApproval row) {
    rows.put(new Key(row.orgId(), row.actionId()), row);
  }

  /** DR-16: removes the organization's requests; answers how many. */
  public synchronized long removeOrganization(OrgId orgId) {
    int before = rows.size();
    rows.keySet().removeIf(k -> k.orgId().equals(orgId));
    return before - rows.size();
  }

  /** DR-16: how many requests the organization still has. */
  public synchronized long rowsOf(OrgId orgId) {
    return rows.keySet().stream().filter(k -> k.orgId().equals(orgId)).count();
  }
}
