package org.enrollcheck.web;

import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.enrollcheck.core.approval.Decision;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Approvals screen's API (SPEC section 4, UI-08, UI-09): every document request across packets, the waiting
 * ones first with their age, reminder count and escalation time; and one call to approve, reject or edit. The
 * decision is recorded under the signed-in user (FR-16).
 */
@RestController
@RequestMapping("/api/approvals")
public class ApprovalController {

  private final WebApprover approver;
  private final PacketRepository store;
  private final ReviewService reviews;

  public ApprovalController(WebApprover approver, PacketRepository store, ReviewService reviews) {
    this.approver = approver;
    this.store = store;
    this.reviews = reviews;
  }

  /** {@code decision}: APPROVE or REJECT. {@code editedDraft} (FR-19) only with APPROVE. */
  public record DecisionRequest(String decision, String reason, String editedDraft) {}

  @GetMapping
  public List<ApiViews.ActionView> list(Principal principal) {
    // TI-05: one organization's queue.
    var orgId = CurrentOrg.of(principal);
    List<ApiViews.ActionView> out = new ArrayList<>(waiting(orgId));
    List<ApiViews.ActionView> decided = new ArrayList<>();
    for (StoredPacket s : store.packets(orgId)) {
      var plugin = reviews.registry().find(s.pluginId());
      var report = store.report(orgId, s.packetId());
      if (plugin.isEmpty() || report.isEmpty()) {
        continue;
      }
      var name = ApiViews.applicantName(s, plugin);
      for (var a : report.get().actions()) {
        decided.add(ApiViews.action(a, s, name, ApiViews.email(s, plugin.get()), report.get().finishedAt(), 0,
            maxReminders(), null, store.decisions(orgId, s.packetId()).get(a.actionId()))
            .addressed(plugin.get(), s).flagged(store.sensitive(orgId, s.packetId(), plugin.get())));
      }
    }
    decided.sort(Comparator.comparing(ApiViews.ActionView::createdAt).reversed());
    out.addAll(decided);
    return out;
  }

  /** What is waiting now, oldest first, as the Approvals screen shows it. */
  List<ApiViews.ActionView> waiting(org.enrollcheck.core.store.OrgId orgId) {
    List<ApiViews.ActionView> out = new ArrayList<>();
    for (var w : approver.waiting()) {
      // Another organization's request is not found in this organization's packets, so it isn't listed.
      var s = store.find(orgId, w.packetId());
      var plugin = s.flatMap(p -> reviews.registry().find(p.pluginId()));
      if (s.isEmpty() || plugin.isEmpty()) {
        continue;
      }
      var a = w.action().withStatus(w.escalated() ? org.enrollcheck.core.model.ActionStatus.ESCALATED
          : org.enrollcheck.core.model.ActionStatus.PENDING_APPROVAL, w.escalated() ? "timer:escalation" : null);
      out.add(ApiViews.action(a, s.get(), ApiViews.applicantName(s.get(), plugin), ApiViews.email(s.get(), plugin.get()),
          w.requestedAt(), w.reminders(), maxReminders(), escalatesAt(w.requestedAt()))
          .addressed(plugin.get(), s.get()).flagged(store.sensitive(orgId, s.get().packetId(), plugin.get())));
    }
    return out;
  }

  /** The packet's waiting actions, for the packet view while its review runs. */
  List<ApiViews.ActionView> waitingFor(org.enrollcheck.core.store.OrgId orgId, String packetId) {
    return waiting(orgId).stream().filter(a -> a.packetId().equals(packetId)).toList();
  }

  @PostMapping("/{actionId}")
  public ResponseEntity<?> decide(@PathVariable("actionId") String actionId, @RequestBody DecisionRequest body,
      Principal principal) {
    String user = SignedInUser.nameOf(principal);
    Decision decision;
    String choice = body == null || body.decision() == null ? "" : body.decision();
    String reason = body == null || body.reason() == null || body.reason().isBlank() ? null : body.reason().strip();
    String edited = body == null || body.editedDraft() == null || body.editedDraft().isBlank() ? null : body.editedDraft();
    switch (choice) {
      case "APPROVE" -> decision = edited == null ? Decision.approved(user) : Decision.approvedWithEdit(user, edited);
      case "REJECT" -> {
        if (edited != null) {
          return error(HttpStatus.BAD_REQUEST, "An edited draft can only be approved, not rejected.");
        }
        decision = Decision.rejected(user, reason);
      }
      default -> {
        return error(HttpStatus.BAD_REQUEST, "Choose Approve or Reject.");
      }
    }
    // FR-16, TI-05: only a user of the packet's organization can decide; for anyone else the request doesn't exist.
    var orgId = CurrentOrg.of(principal);
    // FR-16: names are not unique, so the audit log also records the deciding user's account id.
    var signedIn = SignedInUser.of(principal);
    if (signedIn.isPresent()) {
      decision = decision.byUser(signedIn.get().userId().toString());
    }
    var waiting = approver.find(actionId).filter(w -> store.find(orgId, w.packetId()).isPresent());
    if (waiting.isEmpty()) {
      return error(HttpStatus.NOT_FOUND, "This document request is not waiting for a decision.");
    }
    Optional<WebApprover.Refusal> refused = approver.answer(actionId, decision);
    if (refused.isPresent()) {
      return switch (refused.get()) {
        case UNKNOWN -> error(HttpStatus.NOT_FOUND, "This document request is not waiting for a decision.");
        case ESCALATED -> error(HttpStatus.CONFLICT, "This document request was escalated, so it can no longer be approved here.");
        case ALREADY_DECIDED -> error(HttpStatus.CONFLICT, "Someone already decided on this document request.");
      };
    }
    var w = waiting.orElseThrow();
    var s = store.find(orgId, w.packetId()).orElseThrow();
    var plugin = reviews.registry().find(s.pluginId()).orElseThrow();
    var status = decision.outcome() == Decision.Outcome.APPROVED
        ? org.enrollcheck.core.model.ActionStatus.APPROVED : org.enrollcheck.core.model.ActionStatus.REJECTED;
    var a = w.action().withStatus(status, user);
    if (edited != null) {
      a = a.withDraft(edited);
    }
    return ResponseEntity.ok(ApiViews.action(a, s, ApiViews.applicantName(s, Optional.of(plugin)),
        ApiViews.email(s, plugin), w.requestedAt(), w.reminders(), maxReminders(), null).addressed(plugin, s));
  }

  private int maxReminders() {
    return reviews.settings().approvalTiming().maxReminders();
  }

  /** FR-17: reminders at a fixed delay, then the escalation timer. */
  private Instant escalatesAt(Instant requested) {
    return requested.plus(reviews.settings().approvalTiming().escalatesAfter());
  }

  private static ResponseEntity<ApiErrors.ErrorBody> error(HttpStatus status, String m) {
    return ResponseEntity.status(status).body(new ApiErrors.ErrorBody(m, List.of(m)));
  }
}
