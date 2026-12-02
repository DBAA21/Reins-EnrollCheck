package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.time.Duration;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.testkit.DelegatingStore;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Reviewer's graph tools: a tool call becomes a named query through the Retriever (KR-07), its
 * rows come back as the tool result, and a failed or slow query is an error result, not a hang.
 */
class ReviewerGraphToolsTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  /** Extraction, then the given proposal turns in order, then submit_findings with nothing. */
  private static FakeLlmClient script(org.enrollcheck.core.model.Packet packet,
      org.enrollcheck.core.llm.LlmResponse... proposeTurns) {
    var turns = new java.util.concurrent.atomic.AtomicInteger();
    return new FakeLlmClient().otherwise(req -> {
      if (req.purpose() == Purpose.REVIEWER_EXTRACT) {
        return ReviewerScripts.recordAll(packet);
      }
      int i = turns.getAndIncrement();
      return i < proposeTurns.length ? proposeTurns[i] : ReviewerScripts.submitNothing();
    });
  }

  private static LlmRequest proposeTurn(FakeLlmClient llm, int n) {
    return llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).toList().get(n);
  }

  @Test
  void missingDocumentsAndCitationsForAnswerFromTheGraph() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = script(packet,
        FakeLlmClient.tools(toolUse("missing_documents", "{}")),
        FakeLlmClient.tools(toolUse("citations_for", "{\"requirementId\":\"FP-01\"}")));
    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out)).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(ReviewerScripts.toolResultsText(proposeTurn(llm, 1)))
        .contains("\"requirement\":\"FP-01\"").contains("Proof of identity").contains("Section 1 Identity");
    assertThat(ReviewerScripts.toolResultsText(proposeTurn(llm, 2)))
        .contains("Every holder must provide a proof of identity");

    var graphCalls = ReviewHarness.trajectory(report).stream()
        .filter(e -> e.eventType() == EventType.RETRIEVAL && e.payload().containsKey("rows")).toList();
    assertThat(graphCalls).extracting(e -> e.payload().get("query"))
        .containsExactly("MISSING_DOCUMENTS", "CITATIONS_FOR");
    // Code filled in the packet and plugin; the model only picked the tool and the requirement.
    assertThat(graphCalls.get(0).payload().get("params").toString())
        .contains("packetId=p-missing").contains("pluginId=fake-permit");
  }

  @Test
  void aRequirementThatDoesNotApplyIsRejectedBySchema() {
    var packet = TestPackets.missingIdProof();       // FP-02 applies only to visitors
    var llm = script(packet, FakeLlmClient.tools(toolUse("citations_for", "{\"requirementId\":\"FP-02\"}")));
    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out)).review(packet, ReviewConfig.GROUNDED);
    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(ReviewerScripts.toolResultsText(proposeTurn(llm, 1))).startsWith("ERROR invalid input");
  }

  @Test
  void aSlowGraphQueryBecomesAToolErrorAndTheLoopGoesOn() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = script(packet, FakeLlmClient.tools(toolUse("missing_documents", "{}")));
    var settings = TestSettings.create(out, "timeouts.retriever = 300ms");
    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), settings,
        DelegatingStore.slowQueries(Duration.ofSeconds(2))).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(ReviewerScripts.toolResultsText(proposeTurn(llm, 1))).startsWith("ERROR missing_documents failed");
    assertThat(ReviewHarness.trajectory(report)).anySatisfy(e -> {
      assertThat(e.eventType()).isEqualTo(EventType.TOOL_CALL);
      assertThat(e.payload()).containsEntry("tool", "missing_documents").containsEntry("isError", true);
    });
  }

  @Test
  void aFailedPacketLoadFailsTheSessionBeforeAnyLlmCall() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = ReviewerScripts.happyPath(packet);
    var report = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out), DelegatingStore.failingLoad()).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.FAILED);
    assertThat(report.error()).startsWith("graph load:").contains("scripted graph failure");
    assertThat(llm.callCount()).isZero();
    assertThat(ReviewHarness.trajectory(report)).anySatisfy(e -> {
      assertThat(e.eventType()).isEqualTo(EventType.ERROR);
      assertThat(e.payload()).containsEntry("step", "graph load");
    });
  }
}
