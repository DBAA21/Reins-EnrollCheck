package org.enrollcheck.web;

import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.TrajectoryEvent;

/**
 * UI-04: the plain review phases staff see, from the audit log's events. A phase only moves forward (a regulation
 * search during checking doesn't send it back to "looking up"); DONE or FAILED ends it.
 */
public final class ReviewPhases {

  public static final String READING = "READING";
  public static final String LOOKING_UP = "LOOKING_UP";
  public static final String CHECKING = "CHECKING";
  public static final String DOUBLE_CHECKING = "DOUBLE_CHECKING";
  public static final String PREPARING = "PREPARING";
  public static final String DONE = "DONE";
  public static final String FAILED = "FAILED";

  private static final List<String> ORDER = List.of(READING, LOOKING_UP, CHECKING, DOUBLE_CHECKING, PREPARING);

  private ReviewPhases() {}

  public static boolean isFinal(String phase) {
    return DONE.equals(phase) || FAILED.equals(phase);
  }

  /** The phase after {@code event}, given the current one. */
  public static String next(String current, TrajectoryEvent event) {
    if (isFinal(current)) {
      return current;
    }
    String seen = of(event);
    if (seen == null) {
      return current;
    }
    if (isFinal(seen)) {
      return seen;
    }
    return ORDER.indexOf(seen) > ORDER.indexOf(current) ? seen : current;
  }

  /** The phase one event belongs to, or null if it says nothing about progress. */
  static String of(TrajectoryEvent e) {
    Map<String, Object> p = e.payload() == null ? Map.of() : e.payload();
    return switch (e.eventType()) {
      case SESSION_STARTED, PACKET_LOADED -> READING;
      case GRAPH_LOADED, RETRIEVAL -> LOOKING_UP;
      case LLM_REQUEST -> switch (String.valueOf(p.get("purpose"))) {
        case "REVIEWER_EXTRACT" -> READING;
        case "JUDGE", "REVIEWER_REVISE" -> DOUBLE_CHECKING;
        default -> CHECKING;
      };
      case RULE_RESULT, FINDING_PROPOSED -> CHECKING;
      case VERDICT -> DOUBLE_CHECKING;
      case ACTION_PROPOSED, APPROVAL_REQUESTED -> PREPARING;
      case SESSION_COMPLETED -> "COMPLETED".equals(String.valueOf(p.get("status"))) ? DONE : FAILED;
      default -> null;
    };
  }
}
