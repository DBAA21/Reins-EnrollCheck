package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.IOException;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.util.Json;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The audit log and what people do after a review (SPEC section 4): GET /api/packets/{id}/audit (UI-10, with a raw
 * JSONL download), dismissing a finding (UI-07), marking an unsupported finding reviewed (FR-28), recording a
 * reveal of a masked value (FR-30), and GET /api/outbox. Every mark is logged in the audit log under the signed-in
 * user, so the audit log stays the one record.
 */
@RestController
public class AuditController {

  private final PacketRepository store;
  private final ReviewService reviews;

  private final KnowledgeRepository knowledge;

  private final RequirementRepository requirements;

  /** A dismissal revises or withdraws the waiting document requests built from the issue. */
  private final RequestRevisions revisions;

  public AuditController(PacketRepository store, ReviewService reviews, KnowledgeRepository knowledge,
      RequirementRepository requirements, RequestRevisions revisions) {
    this.revisions = revisions;
    this.knowledge = knowledge;
    this.requirements = requirements;
    this.store = store;
    this.reviews = reviews;
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record AuditEvent(long seq, Instant timestamp, String actor, EventType eventType, String summary, String user,
      Long latencyMs, Long inputTokens, Long outputTokens, String model, Map<String, Object> payload) {}

  public record Note(String reason) {}

  /**
   * A dismissal (UI-07). {@code findingIds} names the other issues of a merged row, dismissed with the one in the path
   * as one step; left out, only that one is dismissed.
   */
  public record Dismissal(String reason, List<String> findingIds) {}

  public record Reveal(String field, String label) {}

  /**
   * UI-10: every event with a plain line, in order. {@code after} and {@code limit} page through it; {@code
   * format=jsonl} downloads the raw audit log.
   */
  @GetMapping("/api/packets/{packetId}/audit")
  public ResponseEntity<?> audit(@PathVariable("packetId") String packetId,
      @RequestParam(name = "format", required = false) String format,
      @RequestParam(name = "after", required = false, defaultValue = "0") long after,
      @RequestParam(name = "limit", required = false, defaultValue = "10000") int limit, Principal principal)
      throws IOException {
    var orgId = CurrentOrg.of(principal);
    StoredPacket s = packet(orgId, packetId);
    List<TrajectoryEvent> events = store.events(orgId, s);
    // FR-29: the plugin's sensitive values are masked in what the API returns, the download included; the
    // unmasked audit log stays in the audit store for the operator.
    var plugin = reviews.registry().find(s.pluginId());
    SensitiveValues sv = plugin.map(p -> store.sensitive(orgId, packetId, p)).orElse(SensitiveValues.NONE);
    if ("jsonl".equals(format)) {
      StringBuilder body = new StringBuilder();
      for (TrajectoryEvent e : events) {
        @SuppressWarnings("unchecked")
        Map<String, Object> masked = (Map<String, Object>) sv.maskTree(e.payload());
        body.append(Json.mapper().writeValueAsString(new TrajectoryEvent(e.sessionId(), e.seq(), e.timestamp(),
            e.actor(), e.eventType(), masked, e.latencyMs(), e.inputTokens(), e.outputTokens()))).append('\n');
      }
      return ResponseEntity.ok()
          .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"audit-" + packetId + ".jsonl\"")
          .contentType(MediaType.parseMediaType("application/x-ndjson"))
          .body(body.toString());
    }
    List<AuditEvent> out = new ArrayList<>();
    for (TrajectoryEvent e : events) {
      if (e.seq() <= after) {
        continue;
      }
      Object model = e.payload() == null ? null : e.payload().get("model");
      @SuppressWarnings("unchecked")
      Map<String, Object> payload = (Map<String, Object>) sv.maskTree(e.payload());
      out.add(new AuditEvent(e.seq(), e.timestamp(), e.actor(), e.eventType(), sv.mask(AuditLines.summary(e)),
          AuditLines.user(e), e.latencyMs(), e.inputTokens(), e.outputTokens(), model == null ? null : model.toString(),
          payload));
      if (out.size() >= limit) {
        break;
      }
    }
    return ResponseEntity.ok(out);
  }

  /**
   * UI-07: a person says a finding is wrong. The reason is required and logged. A merged issue row names its other
   * findings in {@code findingIds}: they are dismissed together, all or none, as one audit event. A document request
   * still waiting for a decision that asks about them is then revised once, or withdrawn when it asks about nothing
   * else (RequestRevisions).
   */
  @PostMapping("/api/packets/{packetId}/findings/{findingId}/dismiss")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void dismiss(@PathVariable("packetId") String packetId, @PathVariable("findingId") String findingId,
      @RequestBody(required = false) Dismissal body, Principal principal) {
    var orgId = CurrentOrg.of(principal);
    String reason = body == null || body.reason() == null ? "" : body.reason().strip();
    if (reason.isEmpty()) {
      throw new UploadException("Say why this issue is wrong.");
    }
    List<Finding> fs = findings(orgId, packetId, findingId, body.findingIds());
    mark(orgId, packetId, fs, Annotation.Kind.DISMISSED, reason, principal, EventType.FINDING_DISMISSED);
    // After the marks: a waiting document request built from these issues is revised, or withdrawn if nothing is left.
    revisions.afterDismissal(orgId, packet(orgId, packetId));
  }

  /**
   * FR-28: a person checked a finding whose citation doesn't resolve. Only for such findings. D16 (b): the mark
   * clears the warning; the finding still can't go into a document request.
   */
  @PostMapping("/api/packets/{packetId}/findings/{findingId}/review")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void review(@PathVariable("packetId") String packetId, @PathVariable("findingId") String findingId,
      @RequestBody(required = false) Note note, Principal principal) {
    var orgId = CurrentOrg.of(principal);
    Finding f = finding(orgId, packetId, findingId);
    // Review H2: judged with the requirements the review ran with, as the packet view shows it (KL-04).
    var plugin = requirements.viewPlugin(orgId, packet(orgId, packetId)).orElseThrow();
    if (ApiViews.supported(f, plugin, knowledge.citations(orgId, plugin.id()))) {
      throw new ConflictException("This issue's sources check out, so there is nothing to mark as reviewed.");
    }
    String reason = note == null || note.reason() == null ? null : note.reason().strip();
    mark(orgId, packetId, List.of(f), Annotation.Kind.REVIEWED, reason, principal, EventType.FINDING_REVIEWED);
  }

  /** FR-30: a person revealed a masked value; the audit log names them and the field. */
  @PostMapping("/api/packets/{packetId}/reveals")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void reveal(@PathVariable("packetId") String packetId, @RequestBody Reveal reveal, Principal principal) {
    var orgId = CurrentOrg.of(principal);
    StoredPacket s = finished(orgId, packetId);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("user", SignedInUser.nameOf(principal));
    payload.put("field", reveal == null || reveal.field() == null ? "" : reveal.field());
    payload.put("label", reveal == null || reveal.label() == null ? "" : reveal.label());
    store.appendToAudit(orgId, s, EventType.VALUE_REVEALED, payload);
  }

  /**
   * Approved document requests that were saved to the outbox (FR-18): nothing is sent. One organization's (TI-05).
   * In hand-off mode they are the EXECUTED approval requests; reviews from before it keep their report's copy.
   */
  @GetMapping("/api/outbox")
  public List<ApiViews.ActionView> outbox(Principal principal) {
    var orgId = CurrentOrg.of(principal);
    List<ApiViews.ActionView> out = new ArrayList<>();
    for (StoredPacket s : store.packets(orgId)) {
      var report = store.report(orgId, s.packetId());
      var plugin = reviews.registry().find(s.pluginId());
      if (report.isEmpty() || plugin.isEmpty()) {
        continue;
      }
      var rows = store.approvals(orgId, s.packetId());
      var sv = store.sensitive(orgId, s.packetId(), plugin.get());
      if (!rows.isEmpty()) {
        var decisions = store.decisions(orgId, s.packetId());
        for (var row : rows) {
          if (row.state() == org.enrollcheck.core.approval.PendingApproval.State.EXECUTED) {
            out.add(ApiViews.action(row, s, ApiViews.applicantName(s, plugin), ApiViews.email(s, plugin.get()),
                reviews.settings().approvalTiming().maxReminders(), reviews.settings().approvalTiming(),
                decisions.get(row.actionId())).addressed(plugin.get(), s)
                .flagged(sv).labelled(report.get().findings(), sv));
          }
        }
        continue;
      }
      for (var a : report.get().actions()) {
        if (a.status() == org.enrollcheck.core.model.ActionStatus.EXECUTED) {
          out.add(ApiViews.action(a, s, ApiViews.applicantName(s, plugin), ApiViews.email(s, plugin.get()),
              report.get().finishedAt(), 0, reviews.settings().approvalTiming().maxReminders(), null)
              .addressed(plugin.get(), s).flagged(sv).labelled(report.get().findings(), sv));
        }
      }
    }
    return out;
  }

  /** One system notice (DR-10) as the outbox keeps it: never sent. */
  public record NoticeView(String id, String kind, String packetId, String body, Instant createdAt) {}

  /** DR-10: the organization's system notices (escalations), newest first. One organization's (TI-05). */
  @GetMapping("/api/outbox/notices")
  public List<NoticeView> notices(Principal principal) {
    return store.notices(CurrentOrg.of(principal)).stream()
        .map(m -> new NoticeView(m.id().toString(),
            m.actionType().substring(org.enrollcheck.core.notify.OutboxNotifier.TYPE_PREFIX.length()), m.packetId(),
            m.body(), m.createdAt()))
        .toList();
  }

  /**
   * Synchronized: two people marking the same issue at once must not both get through (one mark, one event). Across
   * server instances the database's unique constraint keeps the one mark. Several findings (a merged row dismissed as
   * one) are checked first and marked all or none, under one event whose {@code findingId} is the row's lead.
   */
  private synchronized void mark(org.enrollcheck.core.store.OrgId orgId, String packetId, List<Finding> fs,
      Annotation.Kind kind, String reason, Principal principal, EventType type) {
    StoredPacket s = finished(orgId, packetId);
    String user = SignedInUser.nameOf(principal);
    List<String> ids = fs.stream().map(Finding::findingId).toList();
    if (store.annotations(orgId, packetId).stream().anyMatch(a -> a.kind() == kind && ids.contains(a.findingId()))) {
      throw new ConflictException(kind == Annotation.Kind.DISMISSED
          ? "This issue was already dismissed." : "This issue was already marked as reviewed.");
    }
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("findingId", ids.get(0));
    if (kind == Annotation.Kind.DISMISSED) {
      payload.put("findingIds", ids);
    }
    payload.put("user", user);
    if (reason != null) {
      payload.put("reason", reason);
    }
    var event = store.appendToAudit(orgId, s, type, payload);
    try {
      store.annotateAll(orgId, packetId,
          ids.stream().map(id -> new Annotation(kind, id, user, event.timestamp(), reason)).toList());
    } catch (IllegalStateException alreadyMarked) {
      // Another server instance got there first; the database keeps one mark per finding and kind (V4).
      throw new ConflictException(kind == Annotation.Kind.DISMISSED
          ? "This issue was already dismissed." : "This issue was already marked as reviewed.");
    }
  }

  private StoredPacket packet(org.enrollcheck.core.store.OrgId orgId, String packetId) {
    return store.find(orgId, packetId)
        .orElseThrow(() -> new NotFoundException("There is no packet " + packetId + "."));
  }

  /** Marks go into the audit log, which only takes them once the review's own logging has finished. */
  private StoredPacket finished(org.enrollcheck.core.store.OrgId orgId, String packetId) {
    StoredPacket s = packet(orgId, packetId);
    if (store.report(orgId, packetId).isEmpty() || s.sessionId() == null) {
      throw new ConflictException("Wait until the review has finished.");
    }
    return s;
  }

  /**
   * The path's finding first, then the other ones named, each once, in the order given. All are checked before anything
   * is written: a blank entry or more ids than the report has issues is a bad request, an id the report doesn't have
   * is not found. Whether they form one row is not checked: each is a finding of this packet anyway.
   */
  private List<Finding> findings(org.enrollcheck.core.store.OrgId orgId, String packetId, String lead,
      List<String> others) {
    finished(orgId, packetId);
    List<Finding> report = store.report(orgId, packetId).orElseThrow().findings();
    if (others != null && (others.size() > report.size() || others.stream().anyMatch(id -> id == null || id.isBlank()))) {
      throw new UploadException("Name each issue to dismiss, and only issues of this packet.");
    }
    java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
    ids.add(lead);
    if (others != null) {
      ids.addAll(others);
    }
    List<Finding> out = new ArrayList<>();
    for (String id : ids) {
      out.add(report.stream().filter(x -> x.findingId().equals(id)).findFirst()
          .orElseThrow(() -> new NotFoundException("Packet " + packetId + " has no issue " + id + ".")));
    }
    return out;
  }

  private Finding finding(org.enrollcheck.core.store.OrgId orgId, String packetId, String findingId) {
    finished(orgId, packetId);
    Optional<Finding> f = store.report(orgId, packetId).orElseThrow().findings().stream()
        .filter(x -> x.findingId().equals(findingId)).findFirst();
    return f.orElseThrow(() -> new NotFoundException("Packet " + packetId + " has no issue " + findingId + "."));
  }
}
