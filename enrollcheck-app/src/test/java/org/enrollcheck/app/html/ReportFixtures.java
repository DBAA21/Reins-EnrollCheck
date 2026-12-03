package org.enrollcheck.app.html;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.model.Usage;

/** Hand-built daycare-ma reports and trajectories for the page tests. All data is synthetic. */
final class ReportFixtures {

  static final String CHUNK = "eec-606-cmr-7#606-cmr-7-04-7-children-s-records";
  static final Instant START = Instant.parse("2026-12-03T00:46:51.496Z");

  private ReportFixtures() {}

  static Citation citation(String ruleId) {
    return new Citation(ruleId, CHUNK, "606 CMR 7.04(7) Children’s Records");
  }

  static Finding finding(String id, String req, FindingType type, FindingStatus status, String reason,
      List<Evidence> evidence, List<Citation> citations) {
    return new Finding(id, req, req + ":rule", type, Origin.RULE, "Description of " + id, evidence, citations,
        status, reason);
  }

  /** One finding per type and status, three actions, and a trajectory with one event of each kind used. */
  static ReviewReport fullReport() {
    List<Finding> f = new ArrayList<>();
    f.add(finding("f-missing", "DC-02", FindingType.MISSING, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.absence(List.of("d1", "d2"))), List.of(citation("DC-02:presence"))));
    f.add(finding("f-expired", "DC-01", FindingType.EXPIRED, FindingStatus.UNVERIFIED,
        "The cited passage sets no expiry.", List.of(Evidence.quote("d2", 1, "Date: 2024-12-26")),
        List.of(citation("DC-01:expiry"))));
    f.add(finding("f-unsigned", "DC-04", FindingType.UNSIGNED, FindingStatus.PROPOSED, null,
        List.of(Evidence.field("d4", "parentSignature", 1)), List.of(citation("DC-04:signature"))));
    f.add(finding("f-late", "DC-01", FindingType.LATE, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("d2", 1, "Late quote")), List.of(citation("DC-01:rule"))));
    f.add(new Finding("f-inconsistent", "DC-05", null, FindingType.INCONSISTENT, Origin.LLM,
        "Names differ between d1 and d2", List.of(Evidence.quote("d1", 1, "Child's name: A"),
            Evidence.quote("d2", 1, "Child's name: B")), List.of(citation("DC-05:consistency")),
        FindingStatus.VERIFIED, "ok"));
    f.add(finding("f-withdrawn", "DC-05", FindingType.INCONSISTENT, FindingStatus.REJECTED, "withdrawn",
        List.of(Evidence.quote("d1", 1, "Withdrawn quote")), List.of(citation("DC-05:consistency"))));
    List<Action> actions = List.of(
        new Action("a1", "reminder_email", "parent", "Dear parent,\nplease send the exam form.", List.of("f-missing"),
            ActionStatus.EXECUTED, "jordan", "out/outbox/s-a1.txt"),
        new Action("a2", "reminder_email", "parent", "Draft two", List.of("f-late"), ActionStatus.ESCALATED,
            "timer:escalation"),
        new Action("a3", "reminder_email", "parent", "Draft three", List.of("f-late"), ActionStatus.REJECTED,
            "policy:auto-reject"));
    return new ReviewReport("s-1", "dc-x01", "daycare-ma", SessionStatus.COMPLETED, null, "claude-opus-5-5",
        START, START.plusSeconds(22), f, actions, Map.of("findings", f.size()),
        new Usage(3, 6, 12061, 2744, 0.1031), "trajectories/s-1.jsonl");
  }

  static List<TrajectoryEvent> fullTrajectory() {
    List<TrajectoryEvent> e = new ArrayList<>();
    e.add(ev(1, "session", EventType.SESSION_STARTED, Map.of("packetId", "dc-x01", "asOfDate", "2026-09-01")));
    e.add(ev(2, "session", EventType.PACKET_LOADED, Map.of("documents", List.of(
        doc("d1", "emergency-contacts"), doc("d2", "immunization-record"), doc("d4", "enrollment-agreement")))));
    e.add(ev(3, "retriever", EventType.RETRIEVAL, Map.of("chunkIds", List.of(CHUNK))));
    e.add(new TrajectoryEvent("s-1", 4, START.plusSeconds(1), "reviewer", EventType.LLM_RESPONSE,
        Map.of("purpose", "REVIEWER_EXTRACT"), 11017L, 1945L, 300L));
    e.add(ev(5, "rules", EventType.RULE_RESULT, Map.of("requirementId", "DC-01", "outcome", "FAIL",
        "findingIds", List.of("f-expired"))));
    e.add(ev(6, "judge", EventType.VERDICT, Map.of("findingId", "f-withdrawn", "status", "REJECTED",
        "by", "reviewer-withdrawal", "final", true)));
    e.add(ev(7, "session", EventType.ACTION_PROPOSED, Map.of("action", Map.of("actionType", "reminder_email",
        "recipientRole", "parent"))));
    e.add(ev(8, "approval", EventType.APPROVAL_DECIDED, Map.of("actionId", "a1", "outcome", "APPROVED",
        "decidedBy", "jordan")));
    e.add(ev(9, "executor", EventType.ACTION_EXECUTED, Map.of("actionId", "a1", "actionType", "reminder_email")));
    e.add(ev(10, "session", EventType.SESSION_COMPLETED, Map.of("status", "COMPLETED")));
    return e;
  }

  static TrajectoryEvent ev(long seq, String actor, EventType type, Map<String, Object> payload) {
    return new TrajectoryEvent("s-1", seq, START.plusSeconds(seq), actor, type, payload, null, null, null);
  }

  private static Map<String, Object> doc(String id, String type) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("documentId", id);
    m.put("declaredType", type);
    return m;
  }
}
