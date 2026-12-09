package org.enrollcheck.web;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.core.actors.ApprovalActor;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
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
 *
 * <p>Hand-off mode (DR-11): requests are read from the approval store, so their state, age and reminders survive a
 * restart (review finding 7), and only once the packet's report is saved. A decision goes to the durable
 * ApprovalActor, which stores it with its audit event before it answers. The organization is checked before the role:
 * another organization's request is 404, never 403 (review finding 14).
 */
@RestController
@RequestMapping("/api/approvals")
public class ApprovalController {

  static final String NOT_WAITING = "This document request is not waiting for a decision.";
  static final String ALREADY_DECIDED = "Someone already decided on this document request.";
  static final String NEEDS_ORG_ADMIN = "This document request was escalated. Only an Org admin can decide it now.";
  /** The store rolled the decision back (owner decision Q6). */
  static final String NOT_SAVED = "We couldn't save your decision. Nothing changed.";
  /** The decision may or may not have been saved (an ask timeout, or a commit whose answer was lost). */
  static final String NOT_CONFIRMED = "We couldn't confirm your decision. Refresh to see whether it was saved.";

  /** The request was withdrawn: every issue it asked about was dismissed, or its review failed. */
  static final String WITHDRAWN = "This document request was withdrawn. Nothing will be saved to the outbox.";
  /** The request still asked about a dismissed issue; it was brought up to date instead of decided. */
  static final String CHANGED =
      "This document request changed because an issue was dismissed. Look at it again before deciding.";

  private final PacketRepository store;
  private final ReviewService reviews;
  /** Null where no dismissal can happen (hand-built rigs): the safety net still refuses, without revising. */
  private final RequestRevisions revisions;

  public ApprovalController(PacketRepository store, ReviewService reviews) {
    this(store, reviews, null);
  }

  @org.springframework.beans.factory.annotation.Autowired
  public ApprovalController(PacketRepository store, ReviewService reviews, RequestRevisions revisions) {
    this.store = store;
    this.reviews = reviews;
    this.revisions = revisions;
  }

  /** {@code decision}: APPROVE or REJECT. {@code editedDraft} (FR-19) only with APPROVE. */
  public record DecisionRequest(String decision, String reason, String editedDraft) {}

  @GetMapping
  public List<ApiViews.ActionView> list(Principal principal) {
    // TI-05: one organization's queue.
    var orgId = CurrentOrg.of(principal);
    List<ApiViews.ActionView> waiting = new ArrayList<>();
    List<ApiViews.ActionView> decided = new ArrayList<>();
    for (StoredPacket s : store.packets(orgId)) {
      var plugin = reviews.registry().find(s.pluginId());
      if (plugin.isEmpty() || store.report(orgId, s.packetId()).isEmpty()) {
        continue;
      }
      for (var v : actions(orgId, s, plugin.get())) {
        if (v.status().equals(ApiViews.WITHDRAWN)) {
          continue;  // audit log only (DESIGN.md pattern d)
        }
        (v.status().equals("PENDING_APPROVAL") || v.status().equals("ESCALATED") ? waiting : decided).add(v);
      }
    }
    waiting.sort(Comparator.comparing(ApiViews.ActionView::createdAt));
    decided.sort(Comparator.comparing(ApiViews.ActionView::createdAt).reversed());
    List<ApiViews.ActionView> out = new ArrayList<>(waiting);
    out.addAll(decided);
    return out;
  }

  /**
   * A finished review's actions: from its stored requests where it has them, otherwise (wait mode, older reviews) from
   * its report. Empty until the report is saved.
   */
  List<ApiViews.ActionView> actions(OrgId orgId, StoredPacket s, EnrollCheckPlugin plugin) {
    var report = store.report(orgId, s.packetId());
    if (report.isEmpty()) {
      return List.of();
    }
    var name = ApiViews.applicantName(s, Optional.of(plugin));
    var email = ApiViews.email(s, plugin);
    var decisions = store.decisions(orgId, s.packetId());
    var sensitive = store.sensitive(orgId, s.packetId(), plugin);
    List<ApiViews.ActionView> out = new ArrayList<>();
    Set<String> stored = new HashSet<>();
    for (PendingApproval row : store.approvals(orgId, s.packetId())) {
      stored.add(row.actionId());
      out.add(ApiViews.action(row, s, name, email, maxReminders(), reviews.settings().approvalTiming(),
          decisions.get(row.actionId())).addressed(plugin, s).flagged(sensitive)
          .labelled(report.get().findings(), sensitive));
    }
    for (var a : stored.isEmpty() ? report.get().actions() : List.<org.enrollcheck.core.model.Action>of()) {
      {
        out.add(ApiViews.action(a, s, name, email, report.get().finishedAt(), 0, maxReminders(), null,
            decisions.get(a.actionId())).addressed(plugin, s).flagged(sensitive)
            .labelled(report.get().findings(), sensitive));
      }
    }
    return out;
  }

  /** The packet's actions as stored requests show them (the packet view, review finding 7); empty without rows. */
  List<ApiViews.ActionView> stored(OrgId orgId, StoredPacket s, EnrollCheckPlugin plugin) {
    if (store.approvals(orgId, s.packetId()).isEmpty()) {
      return List.of();
    }
    return actions(orgId, s, plugin);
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
    // The organization comes first, the role after (review finding 14).
    var orgId = CurrentOrg.of(principal);
    var row = store.approval(orgId, actionId);
    var packet = row.flatMap(r -> store.find(orgId, r.packetId()));
    // Requests are shown, and decided, only once the review's report is saved (its audit log is complete).
    if (row.isEmpty() || packet.isEmpty() || store.report(orgId, packet.get().packetId()).isEmpty()) {
      return error(HttpStatus.NOT_FOUND, NOT_WAITING);
    }
    if (row.get().state() == PendingApproval.State.WITHDRAWN) {
      return error(HttpStatus.CONFLICT, WITHDRAWN);
    }
    if (!row.get().state().decidable()) {
      return error(HttpStatus.CONFLICT, ALREADY_DECIDED);
    }
    // Safety net: a request that still asks about a dismissed issue (its revision failed or raced) is brought up to
    // date, never approved as it stood. A rejection saves nothing, so it always goes through: a request that can't be
    // rebuilt (its type no longer listed, the store failing) can still be closed.
    if (decision.outcome() == Decision.Outcome.APPROVED
        && RequestRevisions.asksAboutDismissed(store, orgId, row.get(), packet.get())) {
      if (revisions != null) {
        revisions.afterDismissal(orgId, packet.get());
      }
      var now = store.approval(orgId, actionId);
      if (now.isPresent() && now.get().state() == PendingApproval.State.WITHDRAWN) {
        return error(HttpStatus.CONFLICT, WITHDRAWN);
      }
      if (now.isPresent() && now.get().version() != row.get().version()) {
        return error(HttpStatus.CONFLICT, CHANGED);
      }
      // Nothing changed: the approval isn't saved.
      return error(HttpStatus.SERVICE_UNAVAILABLE, NOT_SAVED);
    }
    Role role = role(principal);
    if (row.get().state() == PendingApproval.State.ESCALATED && role != Role.ORG_ADMIN) {
      return error(HttpStatus.FORBIDDEN, NEEDS_ORG_ADMIN);
    }
    // FR-16: names are not unique, so the audit log also records the deciding user's account id.
    var signedIn = SignedInUser.of(principal);
    if (signedIn.isPresent()) {
      decision = decision.byUser(signedIn.get().userId().toString());
    }
    ApprovalActor.DecideReply reply;
    try {
      // The ask has its own timeout (timeouts.decision); this wait is only a backstop a little later.
      reply = reviews.decide(orgId, actionId, decision, role).toCompletableFuture()
          .get(reviews.settings().decisionTimeout().toMillis() + 2000, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return error(HttpStatus.SERVICE_UNAVAILABLE, NOT_CONFIRMED);
    } catch (ExecutionException | TimeoutException e) {
      // Owner decision Q6: the write may have started; we can't say nothing changed.
      return error(HttpStatus.SERVICE_UNAVAILABLE, NOT_CONFIRMED);
    }
    if (reply instanceof ApprovalActor.Accepted accepted) {
      var s = packet.get();
      var plugin = reviews.registry().find(s.pluginId());
      if (plugin.isEmpty()) {
        return ResponseEntity.ok().build();
      }
      var decided = new PacketRepository.Decided(accepted.row().decidedAt(), accepted.row().reason(), edited != null);
      return ResponseEntity.ok(ApiViews.action(accepted.row(), s, ApiViews.applicantName(s, plugin),
          ApiViews.email(s, plugin.get()), maxReminders(), reviews.settings().approvalTiming(), decided)
          .addressed(plugin.get(), s).labelled(store.report(orgId, s.packetId()).map(r -> r.findings())
              .orElse(List.of()), store.sensitive(orgId, s.packetId(), plugin.get())));
    }
    var refused = ((ApprovalActor.Refused) reply).reason();
    return switch (refused) {
      case NOT_FOUND -> error(HttpStatus.NOT_FOUND, NOT_WAITING);
      case ALREADY_DECIDED -> error(HttpStatus.CONFLICT, store.approval(orgId, actionId)
          .filter(r -> r.state() == PendingApproval.State.WITHDRAWN).isPresent() ? WITHDRAWN : ALREADY_DECIDED);
      case NEEDS_ORG_ADMIN -> error(HttpStatus.FORBIDDEN, NEEDS_ORG_ADMIN);
      case STORE_UNAVAILABLE, NOT_READY, TOO_LATE -> error(HttpStatus.SERVICE_UNAVAILABLE, NOT_SAVED);
      case OUTCOME_UNKNOWN -> error(HttpStatus.SERVICE_UNAVAILABLE, NOT_CONFIRMED);
    };
  }

  /** The signed-in user's role; a test's mock user counts by its granted authorities. */
  static Role role(Principal principal) {
    var signedIn = SignedInUser.of(principal);
    if (signedIn.isPresent()) {
      return signedIn.get().role();
    }
    if (principal instanceof org.springframework.security.core.Authentication a && a.getAuthorities().stream()
        .anyMatch(g -> g.getAuthority().equals("ROLE_" + Role.ORG_ADMIN.name()))) {
      return Role.ORG_ADMIN;
    }
    return Role.STAFF;
  }

  private int maxReminders() {
    return reviews.settings().approvalTiming().maxReminders();
  }

  private static ResponseEntity<ApiErrors.ErrorBody> error(HttpStatus status, String m) {
    return ResponseEntity.status(status).body(new ApiErrors.ErrorBody(m, List.of(m)));
  }
}
