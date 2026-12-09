package org.enrollcheck.cli.html;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;

/**
 * DESIGN.md pattern e: each trajectory event as a plain label, an icon, an actor and a one-line summary.
 * Internal names (actors, purposes, tool names, model IDs) stay out of these; they appear only in the
 * row's technical details.
 */
public final class AuditRows {

  public record Row(String label, String icon, String actor, String summary) {
    Row with(String newSummary) {
      return new Row(label, icon, actor, newSummary);
    }
  }

  static final String AUTOMATED = "Automated review";
  static final String SECOND_CHECK = "Automated second check";

  private AuditRows() {}

  /** The label and icon for every event type; {@link #row} adds the summary and actor. */
  public static Row base(EventType t) {
    return switch (t) {
      case SESSION_STARTED -> new Row("Review started", "file-text", AUTOMATED, "");
      case PACKET_LOADED -> new Row("Documents read", "file-text", AUTOMATED, "");
      case GRAPH_LOADED -> new Row("Packet recorded for lookups", "file-text", AUTOMATED, "");
      case RETRIEVAL -> new Row("Searched the regulations", "search", AUTOMATED, "");
      case LLM_REQUEST, LLM_RESPONSE -> new Row("Automated review step", "bot", AUTOMATED, "");
      case TOOL_CALL -> new Row("Looked up information", "wrench", AUTOMATED, "");
      case RULE_RESULT -> new Row("Checked a requirement", "list-checks", AUTOMATED, "");
      case FINDING_PROPOSED -> new Row("Issue found", "circle-alert", AUTOMATED, "");
      case VERDICT -> new Row("Second check", "shield-check", SECOND_CHECK, "");
      case ACTION_PROPOSED -> new Row("Document request proposed", "clock", AUTOMATED, "");
      case APPROVAL_REQUESTED -> new Row("Waiting for approval", "clock", AUTOMATED, "");
      case APPROVAL_DECIDED -> new Row("Decision", "user-check", "", "");
      case REMINDER -> new Row("Approval reminder", "bell", AUTOMATED, "");
      case ESCALATED -> new Row("Escalated", "circle-arrow-up", AUTOMATED, "");
      case ACTION_EXECUTED -> new Row("Saved to outbox", "inbox", AUTOMATED, "");
      case ERROR -> new Row("Problem", "circle-alert", AUTOMATED, "");
      case BUDGET_EXCEEDED -> new Row("Spending limit reached", "circle-alert", AUTOMATED, "");
      case SESSION_COMPLETED -> new Row("Review finished", "circle-check", AUTOMATED, "");
      case FINDING_DISMISSED -> new Row("Issue dismissed", "user-check", "", "");
      case FINDING_REVIEWED -> new Row("Issue marked reviewed", "user-check", "", "");
      case VALUE_REVEALED -> new Row("Hidden value shown", "eye", "", "");
      case APPROVAL_REVISED -> new Row("Document request updated", "file-pen", "", "");
      case APPROVAL_WITHDRAWN -> new Row("Document request withdrawn", "circle-x", "", "");
    };
  }

  public static Row row(TrajectoryEvent e) {
    Row b = base(e.eventType());
    Map<String, Object> p = e.payload() == null ? Map.of() : e.payload();
    return switch (e.eventType()) {
      case SESSION_STARTED -> b.with(str(p, "asOfDate").isEmpty() ? "Review of packet " + str(p, "packetId")
          : "Review of packet " + str(p, "packetId") + " as of " + ReportHtml.date(str(p, "asOfDate")));
      case PACKET_LOADED -> b.with(plural(size(p.get("documents")), "document") + " read");
      case GRAPH_LOADED -> b.with("Packet " + str(p, "packetId") + " saved so the review can look things up");
      case RETRIEVAL -> b.with(plural(size(p.get("chunkIds")), "regulation passage") + " found");
      case LLM_REQUEST -> b.with(purpose(str(p, "purpose")) + ": request sent");
      case LLM_RESPONSE -> b.with(purpose(str(p, "purpose")) + ": answer received"
          + (e.latencyMs() == null ? "" : String.format(" in %.1f s", e.latencyMs() / 1000.0)));
      case TOOL_CALL -> b.with(tool(p));
      case RULE_RESULT -> b.with(str(p, "requirementId") + ": " + switch (str(p, "outcome")) {
        case "PASS" -> "met";
        case "FAIL" -> plural(size(p.get("findingIds")), "issue") + " found";
        default -> "not checked";
      });
      case FINDING_PROPOSED -> b.with(finding(p));
      case VERDICT -> verdict(b, p);
      case ACTION_PROPOSED -> b.with(action(p.get("action")));
      case APPROVAL_REQUESTED -> b.with(Html.humanize(str(p, "actionType")) + " to "
          + str(p, "recipientRole") + " is waiting for a person to approve it");
      case APPROVAL_DECIDED -> decision(b, p);
      case REMINDER -> b.with("Approval reminder " + str(p, "reminder") + " of " + str(p, "of") + " to the approver");
      case ESCALATED -> b.with("Nobody decided after " + plural(intOf(p.get("reminders")), "approval reminder")
          + ". An admin needs to decide");
      case ACTION_EXECUTED -> b.with(Html.humanize(str(p, "actionType")) + " saved to the outbox");
      case ERROR -> b.with("A step of the review failed" + (str(p, "step").isEmpty() ? "" : ": " + step(str(p, "step"))));
      case BUDGET_EXCEEDED -> b.with("The review stopped at its limit for automated steps or cost");
      case SESSION_COMPLETED -> b.with(switch (str(p, "status")) {
        case "COMPLETED" -> "The review finished";
        case "BUDGET_EXCEEDED" -> "The review stopped at its spending limit";
        default -> "The review stopped before it finished";
      });
      case FINDING_DISMISSED -> b.with(str(p, "user") + " dismissed " + dismissed(p) + ": " + str(p, "reason"));
      case FINDING_REVIEWED -> b.with(str(p, "user") + " marked issue " + str(p, "findingId") + " as reviewed");
      case VALUE_REVEALED -> b.with(str(p, "user") + " showed " + str(p, "label"));
      // DESIGN.md pattern e: the actor is the person who dismissed the issue.
      case APPROVAL_REVISED -> new Row(b.label(), b.icon(), str(p, "user"),
          "It no longer asks about " + issues(p.get("removedFindingIds")));
      case APPROVAL_WITHDRAWN -> new Row(b.label(), b.icon(), str(p, "user"),
          "Every issue it asked about was dismissed. Nothing was saved to the outbox");
    };
  }

  private static Row verdict(Row b, Map<String, Object> p) {
    String by = str(p, "by");
    String id = str(p, "findingId");
    String status = str(p, "status");
    boolean auto = by.equals("judge") || by.equals("code") || by.equals("stub");
    String actor = auto ? SECOND_CHECK : AUTOMATED;
    String icon = status.equals("VERIFIED") ? "shield-check" : "shield-alert";
    String summary = switch (status) {
      case "VERIFIED" -> "Double-checked issue " + id;
      case "UNVERIFIED" -> "Disagreed with issue " + id + ". It goes to a person";
      case "REJECTED" -> by.equals("reviewer-withdrawal") ? "Issue " + id + " was withdrawn"
          : "Disagreed with issue " + id + ". It goes back for revision";
      default -> "Checked issue " + id;
    };
    return new Row(b.label(), icon, actor, summary);
  }

  private static Row decision(Row b, Map<String, Object> p) {
    String by = str(p, "decidedBy");
    String actor = by.startsWith("policy:") || by.startsWith("timer:") ? "Automated policy" : by;
    String outcome = switch (str(p, "outcome")) {
      case "APPROVED" -> "Approved";
      case "REJECTED" -> "Rejected";
      case "ESCALATED" -> "Escalated, not approved";
      default -> "Not approved";
    };
    String reason = str(p, "reason");
    return new Row(b.label(), b.icon(), actor, outcome + (reason.isEmpty() ? "" : ": " + reason));
  }

  private static String finding(Map<String, Object> p) {
    if (p.get("finding") instanceof Map<?, ?> f) {
      String type = String.valueOf(f.get("type"));
      String label;
      try {
        label = StatusMapping.type(org.enrollcheck.api.model.FindingType.valueOf(type)).label();
      } catch (IllegalArgumentException ex) {
        label = Html.humanize(type.toLowerCase(java.util.Locale.ROOT));
      }
      return label + ": " + f.get("requirementId") + " (" + f.get("findingId") + ")";
    }
    return "Issue proposed";
  }

  private static String action(Object a) {
    if (a instanceof Map<?, ?> m) {
      return Html.humanize(String.valueOf(m.get("actionType"))) + " to " + m.get("recipientRole");
    }
    return "Document request";
  }

  /** "issue 3" or "issues 3, 4": the ids a revised document request no longer asks about. */
  /** The issues of one dismissal: {@code findingIds} (a merged row dismissed as one), or the older single {@code findingId}. */
  private static String dismissed(Map<String, Object> p) {
    return p.get("findingIds") instanceof Collection<?> c && !c.isEmpty() ? issues(c) : "issue " + str(p, "findingId");
  }

  private static String issues(Object ids) {
    List<String> list = ids instanceof Collection<?> c ? c.stream().map(String::valueOf).toList() : List.of();
    return (list.size() == 1 ? "issue " : "issues ") + String.join(", ", list);
  }

  private static String tool(Map<String, Object> p) {
    String name = str(p, "tool");
    Object input = p.get("input");
    Map<?, ?> in = input instanceof Map<?, ?> m ? m : Map.of();
    if (Boolean.TRUE.equals(p.get("isError"))) {
      return "A step's input was not accepted and was returned for correction";
    }
    return switch (name) {
      case "record_document_fields" -> "Recorded the fields of document " + in.get("documentId");
      case "submit_findings" -> "Reported " + plural(size(in.get("findings")), "issue");
      case "submit_revisions" -> "Revised " + plural(size(in.get("revisions")), "disputed issue");
      case "submit_verdicts" -> "Gave " + plural(size(in.get("verdicts")), "verdict");
      case "search_regulations" -> "Searched the regulations";
      case "missing_documents" -> "Looked up which documents are missing";
      case "requirements_for" -> "Looked up which requirements apply";
      case "citations_for" -> "Looked up the regulations behind a requirement";
      default -> "Used a lookup";
    };
  }

  private static String purpose(String purpose) {
    return switch (purpose) {
      case "REVIEWER_EXTRACT" -> "Reading the documents";
      case "REVIEWER_PROPOSE" -> "Looking for issues";
      case "REVIEWER_REVISE" -> "Revising disputed issues";
      case "JUDGE" -> "Second check";
      case "BASELINE" -> "Looking for issues";
      default -> "Automated review";
    };
  }

  private static String step(String step) {
    String s = step.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    return s.replace("reviewer ", "").replace("judge", "second check");
  }

  static String str(Map<String, Object> p, String key) {
    Object v = p.get(key);
    return v == null ? "" : String.valueOf(v);
  }

  private static int size(Object o) {
    if (o instanceof Collection<?> c) {
      return c.size();
    }
    if (o instanceof Map<?, ?> m) {
      return m.size();
    }
    return 0;
  }

  private static int intOf(Object o) {
    return o instanceof Number n ? n.intValue() : 0;
  }

  static String plural(int n, String noun) {
    return n + " " + noun + (n == 1 ? "" : "s");
  }

  /** Copies of events in the order they are shown. */
  static List<TrajectoryEvent> ordered(List<TrajectoryEvent> events) {
    return events.stream().sorted(java.util.Comparator.comparingLong(TrajectoryEvent::seq)).toList();
  }
}
