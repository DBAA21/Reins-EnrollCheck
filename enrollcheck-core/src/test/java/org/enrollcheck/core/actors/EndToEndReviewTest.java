package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.enrollcheck.core.llm.SchemaValidator;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.report.ReportWriter;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * M1 done-criterion with the fake LLM: a stub packet runs end to end, report.json and a trajectory
 * are written, and the session actor is gone afterwards (FR-06, FR-15, FR-16, FR-20, FR-22).
 */
class EndToEndReviewTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void reviewsAPacketEndToEnd() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = ReviewerScripts.happyPath(packet);
    var approver = ScriptedApprover.approving();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, approver, TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.error()).isNull();

    // LM-09, NFR-07: every LLM call records its provider and model.
    var llmRequests = ReviewHarness.trajectory(report).stream()
        .filter(e -> e.eventType() == org.enrollcheck.core.model.EventType.LLM_REQUEST).toList();
    assertThat(llmRequests).isNotEmpty().allSatisfy(e -> {
      assertThat(e.payload()).containsKey("provider").containsEntry("model", llm.model());
      assertThat(e.payload().get("provider")).isEqualTo(llm.provider());
    });

    // A cited, verified rule finding for the missing document...
    assertThat(report.findings()).filteredOn(f -> f.origin() == Origin.RULE).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.requirementId()).isEqualTo("FP-01");
      assertThat(f.citations()).isNotEmpty();
      assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED);
    });
    // ...and the Reviewer's finding, with evidence and a citation from the corpus.
    assertThat(report.findings()).filteredOn(f -> f.origin() == Origin.LLM).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.INCONSISTENT);
      assertThat(f.evidence()).singleElement().satisfies(e -> assertThat(e.documentId()).isEqualTo("d1"));
      assertThat(f.citations()).extracting(c -> c.chunkId()).containsExactly("permit-rules#section-3-requests");
      assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED);
    });

    // One action from the verified findings, approved by the human.
    assertThat(report.actions()).singleElement().satisfies(a -> {
      assertThat(a.actionType()).isEqualTo(FakePlugin.REMINDER.id());
      assertThat(a.findingIds()).containsExactlyInAnyOrder("FP-01:presence#1", "llm#1");
      // FR-18: an approved action runs through the outbox executor.
      assertThat(a.status()).isEqualTo(ActionStatus.EXECUTED);
      assertThat(a.outboxFile()).isNotNull();
      assertThat(Path.of(a.outboxFile())).exists();
      assertThat(a.decidedBy()).isEqualTo("tester");
      assertThat(a.draft()).contains("Proof of identity is missing from the packet").contains(packet.packetId());
    });
    assertThat(approver.asked()).hasSize(1);

    // report.json is written and valid; the trajectory exists.
    Path reportFile = ReportWriter.reportPath(out, report.sessionId());
    assertThat(reportFile).exists();
    var schema = Json.mapper().readTree(getClass().getClassLoader().getResource(ReportWriter.SCHEMA_RESOURCE));
    assertThat(SchemaValidator.validate(schema, Json.mapper().readTree(reportFile.toFile()))).isEmpty();
    assertThat(Path.of(report.trajectoryPath())).exists();

    // FR-20: one LLM_REQUEST event per call made.
    var types = ReviewHarness.eventTypes(report);
    assertThat(types.stream().filter(t -> t == EventType.LLM_REQUEST).count()).isEqualTo(llm.callCount());
    assertThat(llm.callCount()).isEqualTo(3);
    assertThat(report.usage().llmCalls()).isEqualTo(3);

    // FR-06: no session actor remains.
    testKit.createTestProbe().awaitAssert(Duration.ofSeconds(3), () -> {
      assertThat(harness.activeSessions()).isZero();
      return null;
    });
  }

  @Test
  void aCompletePacketHasNoRuleFindings() throws Exception {
    var packet = TestPackets.complete();
    var llm = new org.enrollcheck.core.testkit.FakeLlmClient()
        .thenRespond(ReviewerScripts.recordAll(packet))
        .thenRespond(ReviewerScripts.submitNothing());
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));

    var report = harness.review(packet);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).isEmpty();
    assertThat(report.actions()).as("no verified findings, so nothing to send").isEmpty();
    assertThat(Files.exists(ReportWriter.reportPath(out, report.sessionId()))).isTrue();
  }
}
