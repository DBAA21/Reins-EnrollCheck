package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.TrajectoryEvent;

/**
 * Packets, reviews, audit events and outboxes in memory, for unit tests and the CLI (DS-03). Every org-scoped read
 * checks the organization, like the PostgreSQL stores. Thread-safe; the audit log is append-only.
 */
public final class InMemoryPacketData implements PacketStore, ReviewStore, AuditStore, OutboxStore, UsageStore {

  private record Key(OrgId orgId, UUID id) {}

  private final Map<Key, PacketRow> packets = new ConcurrentHashMap<>();
  private final Map<Key, ReviewReport> reports = new ConcurrentHashMap<>();
  private final Map<Key, List<Mark>> marks = new ConcurrentHashMap<>();
  /** Session id → its organization and events; a session belongs to exactly one organization. */
  private final Map<String, OrgId> sessionOrg = new ConcurrentHashMap<>();
  private final Map<String, List<TrajectoryEvent>> events = new ConcurrentHashMap<>();
  private final List<OutboxMessage> outbox = new ArrayList<>();

  // ---- PacketStore

  @Override
  public synchronized void save(PacketRow row) {
    if (packets.keySet().stream().anyMatch(k -> k.id().equals(row.packetId()) && !k.orgId().equals(row.orgId()))) {
      throw new IllegalStateException("packet " + row.packetId() + " is not this organization's");
    }
    packets.put(new Key(row.orgId(), row.packetId()), row);
  }

  @Override
  public Optional<PacketRow> find(OrgId orgId, UUID packetId) {
    return Optional.ofNullable(packets.get(new Key(orgId, packetId)));
  }

  @Override
  public List<PacketRow> packets(OrgId orgId) {
    return packets.values().stream().filter(p -> p.orgId().equals(orgId))
        .sorted(Comparator.comparing(PacketRow::createdAt).reversed()).toList();
  }

  @Override
  public List<PacketRow> withStatus(List<String> statuses) {
    return packets.values().stream().filter(p -> statuses.contains(p.status())).toList();
  }

  // ---- ReviewStore

  @Override
  public void saveReport(OrgId orgId, UUID packetId, ReviewReport report) {
    reports.put(new Key(orgId, packetId), report);
  }

  @Override
  public Optional<ReviewReport> report(OrgId orgId, UUID packetId) {
    return Optional.ofNullable(reports.get(new Key(orgId, packetId)));
  }

  @Override
  public synchronized void addMark(OrgId orgId, UUID packetId, Mark mark) {
    var list = marks.computeIfAbsent(new Key(orgId, packetId), k -> new java.util.concurrent.CopyOnWriteArrayList<>());
    if (list.stream().anyMatch(m -> m.kind().equals(mark.kind()) && m.findingId().equals(mark.findingId()))) {
      throw new IllegalStateException("finding " + mark.findingId() + " is already marked " + mark.kind());
    }
    list.add(mark);
  }

  @Override
  public synchronized void addMarks(OrgId orgId, UUID packetId, List<Mark> add) {
    var list = marks.computeIfAbsent(new Key(orgId, packetId), k -> new java.util.concurrent.CopyOnWriteArrayList<>());
    var seen = new java.util.HashSet<String>();
    for (Mark mark : add) {
      if (!seen.add(mark.kind() + "|" + mark.findingId()) || list.stream()
          .anyMatch(m -> m.kind().equals(mark.kind()) && m.findingId().equals(mark.findingId()))) {
        throw new IllegalStateException("finding " + mark.findingId() + " is already marked " + mark.kind());
      }
    }
    list.addAll(add);
  }

  @Override
  public List<Mark> marks(OrgId orgId, UUID packetId) {
    return List.copyOf(marks.getOrDefault(new Key(orgId, packetId), List.of()));
  }

  // ---- AuditStore

  @Override
  public synchronized void append(OrgId orgId, TrajectoryEvent event) {
    OrgId owner = sessionOrg.putIfAbsent(event.sessionId(), orgId);
    if (owner != null && !owner.equals(orgId)) {
      throw new IllegalArgumentException("session " + event.sessionId() + " belongs to another organization");
    }
    var list = events.computeIfAbsent(event.sessionId(), k -> new ArrayList<>());
    if (list.stream().anyMatch(e -> e.seq() == event.seq())) {
      throw new IllegalStateException("seq " + event.seq() + " already written for session " + event.sessionId());
    }
    // Kept as the JSON a real store gives back (plain maps, lists and values), not as the objects passed in.
    Map<String, Object> payload = org.enrollcheck.core.util.Json.mapper().convertValue(event.payload(),
        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
    list.add(new TrajectoryEvent(event.sessionId(), event.seq(), event.timestamp(), event.actor(), event.eventType(),
        payload, event.latencyMs(), event.inputTokens(), event.outputTokens()));
  }

  @Override
  public synchronized TrajectoryEvent appendNext(OrgId orgId, String sessionId, String actor, EventType type,
      Map<String, Object> payload, Instant at) {
    long next = events.getOrDefault(sessionId, List.of()).stream().mapToLong(TrajectoryEvent::seq).max().orElse(0) + 1;
    var event = new TrajectoryEvent(sessionId, next, at, actor, type, payload, null, null, null);
    append(orgId, event);
    return event;
  }

  @Override
  public String location(OrgId orgId, String sessionId) {
    return "audit:" + sessionId;
  }

  @Override
  public synchronized List<TrajectoryEvent> events(OrgId orgId, String sessionId) {
    if (!orgId.equals(sessionOrg.get(sessionId))) {
      return List.of();
    }
    return events.getOrDefault(sessionId, List.of()).stream().sorted(Comparator.comparingLong(TrajectoryEvent::seq))
        .toList();
  }

  // ---- UsageStore (DR-15)

  @Override
  public synchronized List<MonthUsage> monthly(OrgId orgId, java.time.YearMonth from, java.time.YearMonth to,
      java.time.ZoneId zone) {
    return usage(orgId, zone).values().stream()
        .filter(u -> !u.month().isBefore(from) && !u.month().isAfter(to))
        .sorted(Comparator.comparing(MonthUsage::month)).toList();
  }

  @Override
  public synchronized Map<OrgId, MonthUsage> byOrganization(java.time.YearMonth month) {
    Map<OrgId, MonthUsage> out = new java.util.HashMap<>();
    for (OrgId org : new java.util.HashSet<>(sessionOrg.values())) {
      MonthUsage u = usage(org, java.time.ZoneOffset.UTC).get(month);
      if (u != null) {
        out.put(org, u);
      }
    }
    return out;
  }

  private Map<java.time.YearMonth, MonthUsage> usage(OrgId orgId, java.time.ZoneId zone) {
    Map<java.time.YearMonth, MonthUsage> out = new java.util.HashMap<>();
    for (var e : events.entrySet()) {
      if (!orgId.equals(sessionOrg.get(e.getKey()))) {
        continue;
      }
      for (TrajectoryEvent ev : e.getValue()) {
        boolean review = ev.eventType() == EventType.SESSION_STARTED;
        boolean call = ev.eventType() == EventType.LLM_RESPONSE;
        if (!review && !call) {
          continue;
        }
        var month = java.time.YearMonth.from(ev.timestamp().atZone(zone));
        MonthUsage u = out.getOrDefault(month, MonthUsage.none(month));
        out.put(month, new MonthUsage(month, u.reviews() + (review ? 1 : 0), u.llmCalls() + (call ? 1 : 0),
            u.inputTokens() + (call && ev.inputTokens() != null ? ev.inputTokens() : 0),
            u.outputTokens() + (call && ev.outputTokens() != null ? ev.outputTokens() : 0)));
      }
    }
    return out;
  }

  // ---- OutboxStore

  @Override
  public synchronized void add(OutboxMessage message) {
    if (outbox.stream().anyMatch(m -> m.actionId().equals(message.actionId()))) {
      throw new IllegalStateException("action " + message.actionId() + " is already in the outbox");
    }
    outbox.add(message);
  }

  @Override
  public synchronized Optional<OutboxMessage> find(OrgId orgId, String actionId) {
    return outbox.stream().filter(m -> m.orgId().equals(orgId) && m.actionId().equals(actionId)).findFirst();
  }

  @Override
  public synchronized List<OutboxMessage> messages(OrgId orgId) {
    return outbox.stream().filter(m -> m.orgId().equals(orgId))
        .sorted(Comparator.comparing(OutboxMessage::createdAt).reversed()).toList();
  }

  /**
   * DR-16: removes the organization's packets, reports, marks, audit events and outbox messages; answers how many per
   * kind, named like the PostgreSQL tables.
   */
  public synchronized Map<String, Long> removeOrganization(OrgId orgId) {
    Map<String, Long> out = new java.util.LinkedHashMap<>();
    out.put("packets", remove(packets, orgId));
    out.put("review_runs", remove(reports, orgId));
    long marked = marks.entrySet().stream().filter(e -> e.getKey().orgId().equals(orgId))
        .mapToLong(e -> e.getValue().size()).sum();
    remove(marks, orgId);
    out.put("finding_marks", marked);
    var sessions = sessionOrg.entrySet().stream().filter(e -> e.getValue().equals(orgId)).map(Map.Entry::getKey)
        .toList();
    long events = sessions.stream().mapToLong(s -> this.events.getOrDefault(s, List.of()).size()).sum();
    sessions.forEach(s -> {
      sessionOrg.remove(s);
      this.events.remove(s);
    });
    out.put("audit_events", events);
    int before = outbox.size();
    outbox.removeIf(m -> m.orgId().equals(orgId));
    out.put("outbox_messages", (long) (before - outbox.size()));
    return out;
  }

  /** DR-16: how many rows of any kind the organization still has, per kind (only kinds with any). */
  public synchronized Map<String, Long> rowsOf(OrgId orgId) {
    Map<String, Long> out = new java.util.LinkedHashMap<>();
    count(out, "packets", packets.keySet().stream().filter(k -> k.orgId().equals(orgId)).count());
    count(out, "review_runs", reports.keySet().stream().filter(k -> k.orgId().equals(orgId)).count());
    count(out, "finding_marks", marks.keySet().stream().filter(k -> k.orgId().equals(orgId)).count());
    count(out, "audit_events", sessionOrg.values().stream().filter(orgId::equals).count());
    count(out, "outbox_messages", outbox.stream().filter(m -> m.orgId().equals(orgId)).count());
    return out;
  }

  private static void count(Map<String, Long> out, String kind, long n) {
    if (n > 0) {
      out.put(kind, n);
    }
  }

  private static long remove(Map<Key, ?> map, OrgId orgId) {
    int before = map.size();
    map.keySet().removeIf(k -> k.orgId().equals(orgId));
    return before - map.size();
  }
}
