package org.enrollcheck.app.html;

import java.util.Collection;
import java.util.Comparator;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.SessionStatus;

/** DESIGN.md "EnrollCheck patterns", a and i: SPEC enums to label, color pair and Lucide icon. */
public final class StatusMapping {

  /** A status-tag. {@code role} names a fg/bg pair: danger, caution, warning, attention, info, success, neutral. */
  public record Tag(String label, String role, String icon, int severity) {}

  /** The second-check line of a finding row (pattern b.5). {@code role} names the foreground color. */
  public record SecondCheck(String label, String role, String icon) {}

  // Overall packet status order (pattern i): Missing > Expired > Late > Needs signature > Doesn't match
  // > Needs review > Complete. A higher severity is worse.
  public static final Tag MISSING = new Tag("Missing", "danger", "file-x", 7);
  public static final Tag EXPIRED = new Tag("Expired", "caution", "calendar-x", 6);
  public static final Tag LATE = new Tag("Late", "caution", "calendar-clock", 5);
  public static final Tag UNSIGNED = new Tag("Needs signature", "warning", "pen-line", 4);
  public static final Tag INCONSISTENT = new Tag("Doesn't match", "attention", "equal-not", 3);
  public static final Tag NEEDS_REVIEW = new Tag("Needs review", "info", "eye", 2);
  public static final Tag COMPLETE = new Tag("Complete", "success", "circle-check", 1);

  /**
   * A session that stopped (FAILED, BUDGET_EXCEEDED) without a finding for it: neutral "not checked"
   * (DESIGN.md colors, neutral role), never Complete. DESIGN.md pattern j.
   */
  public static final Tag NOT_CHECKED = new Tag("Not checked", "neutral", "circle-dashed", 0);

  /** Pattern b: a finding with no citation that resolves. Shown next to the status tag, never instead of it. */
  public static final Tag NO_VALID_CITATION = new Tag("No valid citation", "neutral", "link-2-off", 0);

  private StatusMapping() {}

  public static Tag type(FindingType t) {
    return switch (t) {
      case MISSING -> MISSING;
      case EXPIRED -> EXPIRED;
      case LATE -> LATE;
      case UNSIGNED -> UNSIGNED;
      case INCONSISTENT -> INCONSISTENT;
    };
  }

  /** The tag a finding shows: its type, or "Needs review" once the second check disagreed (UNVERIFIED). */
  public static Tag finding(Finding f) {
    return f.status() == FindingStatus.UNVERIFIED ? NEEDS_REVIEW : type(f.type());
  }

  /** Null for REJECTED: a withdrawn finding is shown only in the audit trail. */
  public static SecondCheck secondCheck(FindingStatus s) {
    return switch (s) {
      case PROPOSED -> new SecondCheck("Not double-checked yet", "neutral", "shield");
      case VERIFIED -> new SecondCheck("Double-checked", "success", "shield-check");
      case UNVERIFIED -> new SecondCheck("Second check disagreed", "warning", "shield-alert");
      case REJECTED -> null;
    };
  }

  public static Tag action(ActionStatus s) {
    return switch (s) {
      case PROPOSED, PENDING_APPROVAL -> new Tag("Waiting for approval", "info", "clock", 0);
      case APPROVED -> new Tag("Approved", "success", "circle-check", 0);
      case EXECUTED -> new Tag("Approved, saved to outbox", "success", "circle-check", 0);
      case REJECTED -> new Tag("Rejected", "danger", "circle-x", 0);
      case ESCALATED -> new Tag("Escalated, not sent", "attention", "circle-arrow-up", 0);
    };
  }

  /** Whether staff see the finding in the issues list (everything but REJECTED). */
  public static boolean shown(Finding f) {
    return f.status() != FindingStatus.REJECTED;
  }

  /** The most severe tag among the shown findings, or Complete. */
  public static Tag overall(Collection<Finding> findings) {
    return overall(findings, SessionStatus.COMPLETED);
  }

  /** As {@link #overall(Collection)}, but a session that didn't complete is never Complete. */
  public static Tag overall(Collection<Finding> findings, SessionStatus status) {
    return findings.stream().filter(StatusMapping::shown).map(StatusMapping::finding)
        .max(Comparator.comparingInt(Tag::severity))
        .orElse(status == SessionStatus.COMPLETED ? COMPLETE : NOT_CHECKED);
  }
}
