package org.enrollcheck.web;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.core.action.ActionDrafts;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.store.OrgId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * After a person dismisses an issue (UI-07): every document request of the packet's review that is still waiting for
 * a decision (OPEN or ESCALATED) and asks about a dismissed issue is changed. With issues left it asks only about those,
 * its draft rebuilt from the plugin's template (APPROVAL_REVISED); with none left it is WITHDRAWN (APPROVAL_WITHDRAWN).
 * A decided request (APPROVED, EXECUTED, REJECTED, FAILED) never changes.
 *
 * <p>Each change is one version-guarded {@link org.enrollcheck.core.approval.ApprovalStore#transition}: the row and its
 * audit event together. A row that changed meanwhile is read again and judged on what it says now. The dismissed set
 * is every DISMISSED mark of the packet, so running this again converges. Organization-scoped throughout (TI-01).
 */
@Component
public class RequestRevisions {

  private static final Logger log = LoggerFactory.getLogger(RequestRevisions.class);
  private static final int ATTEMPTS = 3;
  static final String WITHDRAWN_REASON = "every issue it asked about was dismissed";

  private final PacketRepository store;
  private final RequirementRepository requirements;
  private final WebApprover approver;

  public RequestRevisions(PacketRepository store, RequirementRepository requirements, WebApprover approver) {
    this.store = store;
    this.requirements = requirements;
    this.approver = approver;
  }

  /**
   * Brings the packet's waiting document requests in line with its dismissed issues. Never throws: a store problem is
   * logged (no document text) and the dismissal stays; the next dismissal or decision tries again.
   */
  public void afterDismissal(OrgId orgId, StoredPacket packet) {
    try {
      revise(orgId, packet);
    } catch (RuntimeException e) {
      log.warn("Could not update the document requests of packet {}: {}", packet.packetId(),
          e.getClass().getSimpleName());
    }
  }

  /** True when a request of the packet's review still asks about an issue someone dismissed. */
  static boolean asksAboutDismissed(PacketRepository store, OrgId orgId, PendingApproval row, StoredPacket packet) {
    if (!Objects.equals(row.sessionId(), packet.sessionId())) {
      return false;
    }
    Set<String> dismissed = dismissed(store.annotations(orgId, row.packetId())).keySet();
    return row.action().findingIds().stream().anyMatch(dismissed::contains);
  }

  private void revise(OrgId orgId, StoredPacket packet) {
    Optional<ReviewReport> report = store.report(orgId, packet.packetId());
    if (report.isEmpty()) {
      return;
    }
    Map<String, Annotation> dismissed = dismissed(store.annotations(orgId, packet.packetId()));
    if (dismissed.isEmpty()) {
      return;
    }
    for (PendingApproval row : store.approvals(orgId, packet.packetId())) {
      // Only the requests of the review whose issues these are (a re-run is another packet, but be strict).
      if (!Objects.equals(row.sessionId(), packet.sessionId())) {
        continue;
      }
      PendingApproval current = row;
      for (int attempt = 0; attempt < ATTEMPTS && current != null; attempt++) {
        if (apply(orgId, packet, report.get(), current, dismissed)) {
          break;
        }
        current = store.approval(orgId, row.actionId()).orElse(null);
      }
    }
  }

  /** True when there is nothing (more) to do for this row; false when it changed meanwhile and must be read again. */
  private boolean apply(OrgId orgId, StoredPacket packet, ReviewReport report, PendingApproval row,
      Map<String, Annotation> dismissed) {
    if (!row.state().decidable()) {
      return true;
    }
    List<String> asked = row.action().findingIds();
    List<String> removed = asked.stream().filter(dismissed::containsKey).toList();
    if (removed.isEmpty()) {
      return true;
    }
    String user = removed.stream().map(dismissed::get).max(Comparator.comparing(Annotation::at))
        .map(Annotation::user).orElse("");
    List<Finding> remaining = report.findings().stream()
        .filter(f -> asked.contains(f.findingId()) && !dismissed.containsKey(f.findingId())).toList();
    if (remaining.isEmpty()) {
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("actionId", row.actionId());
      payload.put("removedFindingIds", removed);
      payload.put("user", user);
      payload.put("reason", WITHDRAWN_REASON);
      Optional<PendingApproval> stored = store.withdrawDismissed(row, payload);
      stored.ifPresent(approver::withdrawn);
      return stored.isPresent();
    }
    Optional<EnrollCheckPlugin> plugin = requirements.viewPlugin(orgId, packet);
    Optional<ActionType> type = plugin.flatMap(p -> p.actionsRequiringApproval().stream()
        .filter(t -> t.id().equals(row.action().actionType())).findFirst());
    if (type.isEmpty()) {
      // The plugin no longer lists this type: change nothing (the approval actor denies it anyway, FR-16).
      log.warn("Document request {} of packet {}: its type is not listed, left as it is", row.actionId(),
          packet.packetId());
      return true;
    }
    Function<String, String> documentTypeOf = id -> plugin.get().requirements().requirement(id)
        .map(Requirement::documentType).orElse(null);
    List<String> ids = remaining.stream().map(Finding::findingId).toList();
    String draft = ActionDrafts.draft(type.get(), packet.packetId(), remaining, documentTypeOf);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("actionId", row.actionId());
    payload.put("findingIds", ids);
    payload.put("removedFindingIds", removed);
    payload.put("draft", draft);
    payload.put("user", user);
    payload.put("cause", EventType.FINDING_DISMISSED.name());
    Optional<PendingApproval> stored = store.revise(row, row.revised(row.action().revised(ids, draft)), payload);
    stored.ifPresent(approver::revised);
    return stored.isPresent();
  }

  private static Map<String, Annotation> dismissed(List<Annotation> marks) {
    return marks.stream().filter(a -> a.kind() == Annotation.Kind.DISMISSED)
        .collect(Collectors.toMap(Annotation::findingId, a -> a, (a, b) -> a, LinkedHashMap::new));
  }
}
