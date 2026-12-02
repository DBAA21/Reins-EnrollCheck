package org.enrollcheck.core.actors;

import akka.actor.testkit.typed.javadsl.TestProbe;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.testkit.TestPackets;

/** Findings about {@link TestPackets#missingIdProof()} for Judge tests. */
final class JudgeFixtures {

  private JudgeFixtures() {}

  static final Packet PACKET = TestPackets.missingIdProof();

  /** An LLM finding whose quote is on d1 page 1. */
  static Finding llmGood(String id) {
    return new Finding(id, "FP-03", null, FindingType.INCONSISTENT, Origin.LLM, "names differ",
        List.of(Evidence.quote("d1", 1, "Holder: Alex Sample")),
        List.of(new Citation("llm:FP-03", "permit-rules#section-3-requests", "Section 3 Requests")),
        FindingStatus.PROPOSED, null);
  }

  /** An LLM finding whose quote is not in the packet. */
  static Finding fabricated(String id) {
    return new Finding(id, "FP-03", null, FindingType.INCONSISTENT, Origin.LLM, "names differ",
        List.of(Evidence.quote("d1", 1, "Signed: Sam Other")),
        List.of(new Citation("llm:FP-03", "permit-rules#section-3-requests", "Section 3 Requests")),
        FindingStatus.PROPOSED, null);
  }

  /** The presence rule's MISSING finding for FP-01. */
  static Finding ruleMissing() {
    return new Finding("FP-01:presence#1", "FP-01", "FP-01:presence", FindingType.MISSING, Origin.RULE,
        "Proof of identity is missing", List.of(Evidence.absence(List.of("d1"))),
        List.of(new Citation("FP-01:presence", "permit-rules#section-1-identity", "Section 1 Identity")),
        FindingStatus.PROPOSED, null);
  }

  /** Every Log the probe received until it stays quiet for a moment. */
  static List<TrajectoryLogger.Log> drain(TestProbe<TrajectoryLogger.Command> probe) {
    List<TrajectoryLogger.Log> out = new ArrayList<>();
    while (true) {
      try {
        out.add((TrajectoryLogger.Log) probe.receiveMessage(Duration.ofMillis(300)));
      } catch (AssertionError e) {
        return out;
      }
    }
  }

  static List<TrajectoryLogger.Log> ofType(List<TrajectoryLogger.Log> logs, EventType type) {
    return logs.stream().filter(l -> l.type() == type).toList();
  }
}
