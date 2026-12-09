package org.enrollcheck.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.files.FileStore;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.packet.PacketAssembler;
import org.enrollcheck.core.packet.PacketValidationException;
import org.enrollcheck.core.store.AuditStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PacketRow;
import org.enrollcheck.core.store.PacketStore;
import org.enrollcheck.core.store.ReviewStore;
import org.enrollcheck.core.util.Json;
import org.springframework.stereotype.Component;

/**
 * The web app's one way to its packets (TI-01): packets, reports, finding marks, audit logs and uploaded files, every
 * call scoped to one organization. Callers get the {@link OrgId} from the signed-in user (CurrentOrg, TI-02); another
 * organization's packet is simply not found. Files go through the FileStore under the organization (DS-07, TI-03).
 */
@Component
public class PacketRepository {

  /** What staff read on a packet whose review a server restart cut off (FR-25, UI-12). */
  public static final String RESTARTED = "The server restarted during the review. Try again.";

  private final PacketStore packets;
  private final ReviewStore reviews;
  private final AuditStore audit;
  private final FileStore files;
  private final Clock clock;
  /** DR-11: the approval requests reviews hand off. */
  private final org.enrollcheck.core.approval.ApprovalStore approvals;
  /** System notices (DR-10) live in the outbox; null where none are kept. */
  private final org.enrollcheck.core.store.OutboxStore outbox;
  /** While a document request waits: the findings so far, rebuilt from the audit log (see PacketService). */
  private final Map<String, List<Finding>> interim = new ConcurrentHashMap<>();
  /** Page text per packet, read back once from its files (they never change); at most LOADED_MAX packets. */
  private final Map<String, Packet> loaded = new ConcurrentHashMap<>();
  private static final int LOADED_MAX = 64;

  /** For tests without approval requests or notices: an empty in-memory approval store on the same audit log. */
  public PacketRepository(PacketStore packets, ReviewStore reviews, AuditStore audit, FileStore files, Clock clock) {
    this(packets, reviews, audit, files, clock, new org.enrollcheck.core.approval.InMemoryApprovalStore(audit), null);
  }

  @org.springframework.beans.factory.annotation.Autowired
  public PacketRepository(PacketStore packets, ReviewStore reviews, AuditStore audit, FileStore files, Clock clock,
      org.enrollcheck.core.approval.ApprovalStore approvals, org.enrollcheck.core.store.OutboxStore outbox) {
    this.packets = packets;
    this.reviews = reviews;
    this.audit = audit;
    this.files = files;
    this.clock = clock;
    this.approvals = approvals;
    this.outbox = outbox;
  }

  // ---- approval requests (DR-11), one organization's

  /** The packet's stored approval requests, oldest first; empty for another organization's packet. */
  public List<org.enrollcheck.core.approval.PendingApproval> approvals(OrgId orgId, String packetId) {
    return approvals.forPacket(orgId, packetId);
  }

  /** The organization's approval requests, oldest first. */
  public List<org.enrollcheck.core.approval.PendingApproval> approvals(OrgId orgId) {
    return approvals.forOrganization(orgId);
  }

  public Optional<org.enrollcheck.core.approval.PendingApproval> approval(OrgId orgId, String actionId) {
    return approvals.find(orgId, actionId);
  }

  /** Startup reconcile: stores requests for actions a report shows pending but no row holds. */
  public void storeApprovals(List<org.enrollcheck.core.approval.PendingApproval> rows) {
    approvals.insert(rows);
  }

  /**
   * FR-25, review finding 1: a request whose packet failed ends WITHDRAWN, with an ERROR event in the audit log, in
   * one store transaction. Answers false when the request had changed meanwhile (nothing written).
   */
  public boolean withdraw(org.enrollcheck.core.approval.PendingApproval row, String why) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("step", "approval");
    payload.put("actionId", row.actionId());
    payload.put("cause", "request withdrawn: " + why + "; the action is not approved");
    return approvals.transition(row, row.withdrawn(why), new org.enrollcheck.core.approval.ApprovalStore.AuditEntry(
        "web", EventType.ERROR, payload, clock.instant())).isPresent();
  }

  /**
   * A waiting request now asks about fewer issues (a person dismissed one): the row and its APPROVAL_REVISED event in
   * one store transaction. Answers the stored row, or empty when the request had changed meanwhile (nothing written).
   */
  public Optional<org.enrollcheck.core.approval.PendingApproval> revise(
      org.enrollcheck.core.approval.PendingApproval row, org.enrollcheck.core.approval.PendingApproval next,
      Map<String, Object> payload) {
    return approvals.transition(row, next, new org.enrollcheck.core.approval.ApprovalStore.AuditEntry(
        "web", EventType.APPROVAL_REVISED, payload, clock.instant()));
  }

  /**
   * Every issue a waiting request asked about was dismissed: it ends WITHDRAWN with an APPROVAL_WITHDRAWN event, in
   * one store transaction. Answers the stored row, or empty when the request had changed meanwhile.
   */
  public Optional<org.enrollcheck.core.approval.PendingApproval> withdrawDismissed(
      org.enrollcheck.core.approval.PendingApproval row, Map<String, Object> payload) {
    return approvals.transition(row, row.withdrawn(RequestRevisions.WITHDRAWN_REASON),
        new org.enrollcheck.core.approval.ApprovalStore.AuditEntry("web", EventType.APPROVAL_WITHDRAWN, payload,
            clock.instant()));
  }

  /** DR-10: the organization's system notices (escalations), newest first. */
  public List<org.enrollcheck.core.store.OutboxMessage> notices(OrgId orgId) {
    if (outbox == null) {
      return List.of();
    }
    return outbox.messages(orgId).stream()
        .filter(m -> m.actionType() != null && m.actionType().startsWith(org.enrollcheck.core.notify.OutboxNotifier.TYPE_PREFIX))
        .toList();
  }

  // ---- packets

  public Optional<StoredPacket> find(OrgId orgId, String packetId) {
    return uuid(packetId).flatMap(id -> packets.find(orgId, id)).map(PacketRepository::read);
  }

  /** The organization's packets, newest first. */
  public List<StoredPacket> packets(OrgId orgId) {
    return packets.packets(orgId).stream().map(PacketRepository::read).toList();
  }

  public void save(StoredPacket p) {
    packets.save(new PacketRow(OrgId.of(p.orgId()), UUID.fromString(p.packetId()), p.pluginId(), p.status().name(),
        p.createdAt(), write(p)));
  }

  /** FR-25: packets in these statuses in every organization (the restart and shutdown sweeps only). */
  public List<StoredPacket> withStatus(List<PacketStatus> statuses) {
    return packets.withStatus(statuses.stream().map(Enum::name).toList()).stream().map(PacketRepository::read).toList();
  }

  // ---- reports and marks

  public Optional<ReviewReport> report(OrgId orgId, String packetId) {
    return uuid(packetId).flatMap(id -> reviews.report(orgId, id));
  }

  public void saveReport(OrgId orgId, String packetId, ReviewReport report) {
    reviews.saveReport(orgId, UUID.fromString(packetId), report);
  }

  public List<Finding> interim(OrgId orgId, String packetId) {
    return interim.getOrDefault(orgId + "|" + packetId, List.of());
  }

  public void saveInterim(OrgId orgId, String packetId, List<Finding> findings) {
    interim.put(orgId + "|" + packetId, List.copyOf(findings));
  }

  /** Once the review has finished, its report holds the findings. */
  public void clearInterim(OrgId orgId, String packetId) {
    interim.remove(orgId + "|" + packetId);
  }

  public List<Annotation> annotations(OrgId orgId, String packetId) {
    return uuid(packetId).map(id -> reviews.marks(orgId, id).stream()
        .map(m -> new Annotation(Annotation.Kind.valueOf(m.kind()), m.findingId(), m.user(), m.at(), m.reason()))
        .toList()).orElse(List.of());
  }

  public void annotate(OrgId orgId, String packetId, Annotation a) {
    reviews.addMark(orgId, UUID.fromString(packetId),
        new ReviewStore.Mark(a.kind().name(), a.findingId(), a.user(), a.at(), a.reason()));
  }

  /** Several marks at once, all or none (a merged issue row dismissed as one); a mark already there throws. */
  public void annotateAll(OrgId orgId, String packetId, List<Annotation> marks) {
    reviews.addMarks(orgId, UUID.fromString(packetId), marks.stream()
        .map(a -> new ReviewStore.Mark(a.kind().name(), a.findingId(), a.user(), a.at(), a.reason())).toList());
  }

  // ---- audit log

  /** The packet's latest session's audit log, in order; empty before its review has a session. */
  public List<TrajectoryEvent> events(OrgId orgId, StoredPacket p) {
    return p.sessionId() == null ? List.of() : audit.events(orgId, p.sessionId());
  }

  /** A person's later mark on a finished review, after its last event (UI-07, FR-28, FR-30). */
  public TrajectoryEvent appendToAudit(OrgId orgId, StoredPacket p, EventType type, Map<String, Object> payload) {
    return audit.appendNext(orgId, p.sessionId(), "web", type, payload, clock.instant());
  }

  /** When and why each action of a finished review was decided, from its audit log. */
  public record Decided(Instant at, String reason, boolean edited) {}

  public Map<String, Decided> decisions(OrgId orgId, String packetId) {
    var s = find(orgId, packetId);
    if (s.isEmpty() || report(orgId, packetId).isEmpty()) {
      return Map.of();
    }
    Map<String, Decided> out = new LinkedHashMap<>();
    for (var e : events(orgId, s.get())) {
      if (e.eventType() == EventType.APPROVAL_DECIDED || e.eventType() == EventType.ESCALATED) {
        Object reason = e.payload().get("reason");
        out.put(String.valueOf(e.payload().get("actionId")), new Decided(e.timestamp(),
            reason == null ? null : String.valueOf(reason), e.payload().get("editedDraft") != null));
      }
    }
    return out;
  }

  /** FR-29: the packet's sensitive values, from its form and the fields its review recorded. */
  public SensitiveValues sensitive(OrgId orgId, String packetId, EnrollCheckPlugin plugin) {
    return find(orgId, packetId).map(s -> SensitiveValues.of(s, plugin, events(orgId, s)))
        .orElse(SensitiveValues.NONE);
  }

  // ---- files

  /** Stores one uploaded file of a packet; answers its key (DS-07). */
  public String putFile(OrgId orgId, String packetId, String storedName, byte[] content) {
    String key = "packets/" + packetId + "/" + storedName;
    files.put(orgId.toString(), key, content);
    return key;
  }

  /** TI-03: a document's file, only within the packet's own organization. */
  public Optional<byte[]> documentBytes(OrgId orgId, String packetId, String documentId) {
    return find(orgId, packetId).flatMap(s -> s.documents().stream()
            .filter(d -> d.documentId().equals(documentId)).findFirst())
        .flatMap(d -> files.get(orgId.toString(), d.fileKey()));
  }

  /** The packet with its page text, read back from its files as the review read them. */
  public Optional<Packet> documents(OrgId orgId, String packetId) {
    var found = find(orgId, packetId);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    StoredPacket s = found.get();
    if (loaded.size() >= LOADED_MAX) {
      loaded.clear();  // a cache only: the files are read again when needed
    }
    return Optional.of(loaded.computeIfAbsent(orgId + "|" + packetId, k -> {
      List<PacketAssembler.DocumentContent> docs = new ArrayList<>();
      for (var d : s.documents()) {
        byte[] bytes = files.get(orgId.toString(), d.fileKey())
            .orElseThrow(() -> new UncheckedIOException(new IOException("missing file for " + d.documentId())));
        docs.add(new PacketAssembler.DocumentContent(d.documentId(), d.typeId(), d.fileName(), bytes));
      }
      try {
        return PacketAssembler.assemble(s.packetId(), s.pluginId(), s.asOfDate(), s.applicant(), docs);
      } catch (PacketValidationException e) {
        throw new UncheckedIOException(new IOException(String.join("; ", e.problems())));
      }
    }));
  }

  /** DR-16: drops the organization's cached findings and page text. */
  public void evict(OrgId orgId) {
    String prefix = orgId + "|";
    interim.keySet().removeIf(k -> k.startsWith(prefix));
    loaded.keySet().removeIf(k -> k.startsWith(prefix));
  }

  /**
   * DR-16: removes the packet's file folder if it is empty, and the organization's folder if that is empty then; for
   * an upload that lost the race with its organization's deletion.
   */
  public void pruneFolders(OrgId orgId, String packetId) {
    files.pruneEmpty(orgId.toString(), "packets/" + packetId);
  }

  /** Removes files of an upload that was refused before its packet was saved. */
  public void deleteFiles(OrgId orgId, List<String> keys) {
    keys.forEach(k -> files.delete(orgId.toString(), k));
  }

  // ---- helpers

  private static Optional<UUID> uuid(String id) {
    try {
      return Optional.of(UUID.fromString(id));
    } catch (IllegalArgumentException | NullPointerException e) {
      return Optional.empty();
    }
  }

  private static StoredPacket read(PacketRow row) {
    try {
      return Json.mapper().readValue(row.data(), StoredPacket.class);
    } catch (IOException e) {
      throw new UncheckedIOException("unreadable packet " + row.packetId(), e);
    }
  }

  private static String write(StoredPacket p) {
    try {
      return Json.mapper().writeValueAsString(p);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
