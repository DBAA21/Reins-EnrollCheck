package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The SessionActor walks every phase in order; the trajectory replays it (FR-21). */
class SessionPhasesTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void phasesRunInOrder() throws Exception {
    var packet = TestPackets.missingIdProof();
    var harness = new ReviewHarness(testKit, new FakePlugin(), ReviewerScripts.happyPath(packet),
        ScriptedApprover.approving(), TestSettings.create(out));

    var report = harness.review(packet);
    List<TrajectoryEvent> events = ReviewHarness.trajectory(report);

    // seq strictly increases from 1.
    for (int i = 0; i < events.size(); i++) {
      assertThat(events.get(i).seq()).isEqualTo(i + 1);
    }
    // First occurrence of each event type follows the phase order.
    var firstSeen = new ArrayList<>(new LinkedHashSet<>(events.stream().map(TrajectoryEvent::eventType).toList()));
    assertThat(firstSeen).containsSubsequence(
        EventType.SESSION_STARTED, EventType.PACKET_LOADED, EventType.RETRIEVAL, EventType.LLM_REQUEST,
        EventType.LLM_RESPONSE, EventType.TOOL_CALL, EventType.RULE_RESULT, EventType.FINDING_PROPOSED,
        EventType.VERDICT, EventType.ACTION_PROPOSED, EventType.APPROVAL_REQUESTED, EventType.APPROVAL_DECIDED,
        EventType.SESSION_COMPLETED);
    assertThat(events.get(events.size() - 1).eventType()).isEqualTo(EventType.SESSION_COMPLETED);

    // FR-13: exactly one verdict per finding.
    assertThat(events.stream().filter(e -> e.eventType() == EventType.VERDICT).map(e -> e.payload().get("findingId")))
        .containsExactlyInAnyOrderElementsOf(report.findings().stream().map(f -> (Object) f.findingId()).toList());

    // FR-08: each retrieval logs its query, chunk IDs and scores.
    var retrieval = events.stream().filter(e -> e.eventType() == EventType.RETRIEVAL).toList();
    assertThat(retrieval).hasSize(2);
    assertThat(retrieval.get(0).payload().get("query").toString()).startsWith("requirements:");
    assertThat(retrieval.get(0).payload().get("chunkIds").toString()).contains("permit-rules#section-1-identity");
    assertThat(retrieval.get(0).payload().get("scores").toString()).contains("permit-rules#section-1-identity=1.0");
    assertThat(retrieval.get(1).payload()).containsEntry("query", "signed request form");

    // FR-04: page text is logged.
    var loaded = events.stream().filter(e -> e.eventType() == EventType.PACKET_LOADED).findFirst().orElseThrow();
    assertThat(loaded.payload().toString()).contains("Holder: Alex Sample");

    // FR-21: LLM events carry model, tokens and latency.
    var llmResponse = events.stream().filter(e -> e.eventType() == EventType.LLM_RESPONSE).findFirst().orElseThrow();
    assertThat(llmResponse.payload()).containsKey("model");
    assertThat(llmResponse.inputTokens()).isEqualTo(100L);
    assertThat(llmResponse.latencyMs()).isNotNull();
  }
}
