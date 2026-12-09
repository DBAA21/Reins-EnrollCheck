package org.enrollcheck.web;

import java.util.Collection;
import java.util.Map;
import org.enrollcheck.core.model.TrajectoryEvent;

/**
 * UI-10: one plain line per audit-log event, in staff words ("second check", "issue", "saved to the outbox"), never
 * internal names. A deliberate twin of the CLI's AuditRows for report.html: the web can't depend on the CLI, and
 * that class is being restyled in another session.
 */
public final class AuditLines {

  private AuditLines() {}

  /** Who did it, for a person's step; null for automated steps. */
  public static String user(TrajectoryEvent e) {
    Map<String, Object> p = payload(e);
    return switch (e.eventType()) {
      case APPROVAL_DECIDED -> decidedByPerson(str(p, "decidedBy"));
      case FINDING_DISMISSED, FINDING_REVIEWED, VALUE_REVEALED, APPROVAL_REVISED, APPROVAL_WITHDRAWN ->
          emptyToNull(str(p, "user"));
      default -> null;
    };
  }

  public static String summary(TrajectoryEvent e) {
    Map<String, Object> p = payload(e);
    return switch (e.eventType()) {
      case SESSION_STARTED -> "Review started";
      case PACKET_LOADED -> count(p.get("documents"), "document") + " read";
      case GRAPH_LOADED -> "Packet recorded for lookups";
      case RETRIEVAL -> "Looked up regulations: " + count(p.get("chunkIds"), "passage") + " found";
      case LLM_REQUEST -> step(str(p, "purpose")) + ": request sent";
      case LLM_RESPONSE -> step(str(p, "purpose")) + ": answer received";
      case TOOL_CALL -> "Looked up information" + (Boolean.TRUE.equals(p.get("isError")) ? " (it didn't work)" : "");
      case RULE_RESULT -> ruleResult(p);
      case FINDING_PROPOSED -> "Issue found: " + findingSummary(p.get("finding"));
      case VERDICT -> "Second check " + switch (str(p, "status")) {
        case "VERIFIED" -> "confirmed issue " + str(p, "findingId");
        case "REJECTED" -> "rejected issue " + str(p, "findingId") + reason(p);
        case "UNVERIFIED" -> "could not confirm issue " + str(p, "findingId") + ": it needs a human look";
        default -> "looked at issue " + str(p, "findingId");
      };
      case ACTION_PROPOSED -> "Document request drafted";
      case APPROVAL_REQUESTED -> "Document request waiting for approval";
      case APPROVAL_DECIDED -> switch (str(p, "outcome")) {
        case "APPROVED" -> str(p, "decidedBy") + " approved the document request"
            + (p.containsKey("editedDraft") ? " after editing it" : "");
        case "REJECTED" -> str(p, "decidedBy") + " rejected the document request" + reason(p);
        default -> "No decision on the document request" + reason(p);
      };
      case REMINDER -> "Approval reminder " + str(p, "reminder") + " sent";
      case ESCALATED -> "Escalated: nobody decided after the approval reminders";
      case ACTION_EXECUTED -> "Document request saved to the outbox. Nothing was sent";
      case ERROR -> "A step of the review failed" + (str(p, "step").isEmpty() ? "" : " (" + str(p, "step") + ")");
      case BUDGET_EXCEEDED -> "The review stopped at its limit of steps or cost";
      case SESSION_COMPLETED -> switch (str(p, "status")) {
        case "COMPLETED" -> "Review finished";
        case "BUDGET_EXCEEDED" -> "Review stopped at its limit";
        default -> "Review stopped before it finished";
      };
      case FINDING_DISMISSED -> str(p, "user") + " dismissed " + dismissed(p) + reason(p);
      case FINDING_REVIEWED -> str(p, "user") + " marked issue " + str(p, "findingId") + " as reviewed";
      case VALUE_REVEALED -> str(p, "user") + " showed a hidden value: " + str(p, "label");
      case APPROVAL_REVISED -> "Document request updated: it no longer asks about " + issues(p.get("removedFindingIds"));
      case APPROVAL_WITHDRAWN -> "Document request withdrawn: every issue it asked about was dismissed. "
          + "Nothing was saved to the outbox";
    };
  }

  /**
   * One RULE_RESULT is one check of a requirement, not the whole requirement (demo polish P6): a requirement with
   * three checks logs three results, so each line names its check ("Requirement R-1, signature check: passed").
   */
  private static String ruleResult(Map<String, Object> p) {
    String requirement = "Requirement " + str(p, "requirementId");
    String outcome = str(p, "outcome");
    if (outcome.equals("NOT_APPLICABLE")) {
      return requirement + ": does not apply";
    }
    String check = checkName(str(p, "ruleId"));
    return requirement + (check.isEmpty() ? "" : ", " + check + " check") + ": " + switch (outcome) {
      case "PASS" -> "passed";
      case "FAIL" -> count(p.get("findingIds"), "issue") + " found";
      case "SKIPPED" -> "skipped, the document is missing";
      default -> "could not be checked";
    };
  }

  /** The check part of a rule id ({@code <requirementId>:<check>}) in plain words; empty without one. */
  private static String checkName(String ruleId) {
    int colon = ruleId.indexOf(':');
    String kind = colon < 0 ? "" : ruleId.substring(colon + 1);
    return switch (kind) {
      case "presence" -> "on-file";
      default -> kind.replace('-', ' ').replace('_', ' ').strip();
    };
  }

  private static String step(String purpose) {
    return switch (purpose) {
      case "REVIEWER_EXTRACT" -> "Reading the documents";
      case "REVIEWER_PROPOSE", "BASELINE" -> "Checking the packet";
      case "REVIEWER_REVISE" -> "Correcting issues";
      case "JUDGE" -> "Second check";
      default -> "Automated step";
    };
  }

  private static String findingSummary(Object finding) {
    if (finding instanceof Map<?, ?> f) {
      Object s = f.get("summary") != null ? f.get("summary") : f.get("description");
      return s == null ? "" : String.valueOf(s);
    }
    return "";
  }

  /** The issues of one dismissal: {@code findingIds} (a merged row dismissed as one), or the older single {@code findingId}. */
  private static String dismissed(Map<String, Object> p) {
    return p.get("findingIds") instanceof Collection<?> c && !c.isEmpty() ? issues(c) : "issue " + str(p, "findingId");
  }

  /** "issue 3" or "issues 3, 4". */
  private static String issues(Object ids) {
    var list = ids instanceof Collection<?> c ? c.stream().map(String::valueOf).toList() : java.util.List.<String>of();
    return (list.size() == 1 ? "issue " : "issues ") + String.join(", ", list);
  }

  private static String reason(Map<String, Object> p) {
    String r = str(p, "reason");
    return r.isEmpty() ? "" : ": " + r;
  }

  private static String count(Object list, String noun) {
    int n = list instanceof Collection<?> c ? c.size() : 0;
    return n + " " + noun + (n == 1 ? "" : "s");
  }

  /** Approvals by a timer or policy are not a person's. */
  private static String decidedByPerson(String by) {
    return by.isEmpty() || by.contains(":") ? null : by;
  }

  private static String emptyToNull(String s) {
    return s.isEmpty() ? null : s;
  }

  private static String str(Map<String, Object> p, String key) {
    Object v = p.get(key);
    return v == null ? "" : String.valueOf(v).strip();
  }

  private static Map<String, Object> payload(TrajectoryEvent e) {
    return e.payload() == null ? Map.of() : e.payload();
  }
}
