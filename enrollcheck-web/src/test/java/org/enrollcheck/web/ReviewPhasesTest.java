package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.junit.jupiter.api.Test;

class ReviewPhasesTest {

  private static TrajectoryEvent e(EventType type, Map<String, Object> payload) {
    return new TrajectoryEvent("s", 1, Instant.now(), "session", type, payload, null, null, null);
  }

  @Test
  void eventsMapToPlainPhasesThatOnlyMoveForward() {
    String p = ReviewPhases.READING;
    p = ReviewPhases.next(p, e(EventType.GRAPH_LOADED, Map.of()));
    assertThat(p).isEqualTo(ReviewPhases.LOOKING_UP);
    p = ReviewPhases.next(p, e(EventType.LLM_REQUEST, Map.of("purpose", "REVIEWER_EXTRACT")));
    assertThat(p).as("never backwards").isEqualTo(ReviewPhases.LOOKING_UP);
    p = ReviewPhases.next(p, e(EventType.LLM_REQUEST, Map.of("purpose", "REVIEWER_PROPOSE")));
    assertThat(p).isEqualTo(ReviewPhases.CHECKING);
    p = ReviewPhases.next(p, e(EventType.RETRIEVAL, Map.of()));
    assertThat(p).isEqualTo(ReviewPhases.CHECKING);
    p = ReviewPhases.next(p, e(EventType.LLM_REQUEST, Map.of("purpose", "JUDGE")));
    assertThat(p).isEqualTo(ReviewPhases.DOUBLE_CHECKING);
    p = ReviewPhases.next(p, e(EventType.APPROVAL_REQUESTED, Map.of()));
    assertThat(p).isEqualTo(ReviewPhases.PREPARING);
    p = ReviewPhases.next(p, e(EventType.SESSION_COMPLETED, Map.of("status", "COMPLETED")));
    assertThat(p).isEqualTo(ReviewPhases.DONE);
    assertThat(ReviewPhases.next(p, e(EventType.SESSION_STARTED, Map.of()))).as("final stays final").isEqualTo(ReviewPhases.DONE);
  }

  @Test
  void aSessionThatDidNotCompleteEndsFailed() {
    assertThat(ReviewPhases.next(ReviewPhases.CHECKING, e(EventType.SESSION_COMPLETED, Map.of("status", "BUDGET_EXCEEDED"))))
        .isEqualTo(ReviewPhases.FAILED);
  }
}
