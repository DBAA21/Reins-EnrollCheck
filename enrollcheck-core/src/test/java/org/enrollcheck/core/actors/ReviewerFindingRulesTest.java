package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.SessionStatus;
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

/** Which findings each config's Reviewer may submit, and how invalid ones get the corrective retry (FR-09, FR-10). */
class ReviewerFindingRulesTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  private ReviewHarness harness(FakeLlmClient llm) {
    return new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));
  }

  private static String finding(String type, String evidence, String citation) {
    return """
        {"summary":"s","findings":[{"type":"%s","requirementId":"FP-03","summary":"The documents disagree.","description":"d",
          "evidence":%s,"citations":["%s"]}]}""".formatted(type, evidence, citation);
  }

  @Test
  void groundedRejectsATypeTheRulesOwnThenAcceptsTheCorrection() throws Exception {
    var packet = TestPackets.missingIdProof();
    var turns = new java.util.concurrent.atomic.AtomicInteger();
    var llm = new FakeLlmClient().otherwise(req -> req.purpose() == Purpose.REVIEWER_EXTRACT
        ? ReviewerScripts.recordAll(packet)
        : turns.getAndIncrement() == 0
            ? FakeLlmClient.tools(toolUse("submit_findings", finding("UNSIGNED",
                "[{\"documentId\":\"d1\",\"page\":1,\"quote\":\"Signed: Alex Sample\"}]", "permit-rules#section-3-requests")))
            : ReviewerScripts.submitNothing());

    var report = harness(llm).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).noneMatch(f -> f.origin() == Origin.LLM);
    var retry = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).toList().get(1);
    assertThat(ReviewerScripts.toolResultsText(retry)).startsWith("ERROR invalid input");
  }

  @Test
  void baselineAcceptsEveryTypeButNeedsEvidenceExceptForMissing() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", finding("UNSIGNED", "[]",
            "permit-rules#section-3-requests"))))
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", finding("UNSIGNED",
            "[{\"documentId\":\"d1\",\"page\":1,\"quote\":\"Signed: Alex Sample\"}]", "permit-rules#section-3-requests"))));

    var report = harness(llm).review(packet, ReviewConfig.LLM_ONLY);

    assertThat(report.findings()).singleElement().satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.UNSIGNED));
    assertThat(ReviewerScripts.toolResultsText(llm.requests().get(1)))
        .contains("a UNSIGNED finding needs at least one evidence quote");
  }

  @Test
  void aBaselineMissingFindingKeepsItsQuoteWhenItHasOne() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient().thenRespond(FakeLlmClient.tools(toolUse("submit_findings", finding("MISSING",
        "[{\"documentId\":\"d1\",\"page\":1,\"quote\":\"Holder: Alex Sample\"}]", "permit-rules#section-3-requests"))));
    var report = harness(llm).review(packet, ReviewConfig.LLM_ONLY);
    assertThat(report.findings()).singleElement().satisfies(f -> assertThat(f.evidence())
        .containsExactly(org.enrollcheck.api.model.Evidence.quote("d1", 1, "Holder: Alex Sample")));
  }

  @Test
  void aCitationOutsideTheCorpusIsRejected() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", finding("MISSING", "[]", "made-up#section-9"))))
        .thenRespond(ReviewerScripts.submitNothing());

    var report = harness(llm).review(packet, ReviewConfig.LLM_ONLY);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).isEmpty();
    assertThat(ReviewerScripts.toolResultsText(llm.requests().get(1)))
        .contains("citation made-up#section-9 is not a chunkId of this corpus");
  }

  /** FR-10: the schema rejects a finding without its plain-language summary; the model gets one correction. */
  @Test
  void aFindingWithoutSummaryIsRejected() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", finding("MISSING", "[]",
            "permit-rules#section-1-identity").replace("\"summary\":\"The documents disagree.\",", ""))))
        .thenRespond(ReviewerScripts.submitNothing());

    var report = harness(llm).review(packet, ReviewConfig.LLM_ONLY);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).isEmpty();
    assertThat(ReviewerScripts.toolResultsText(llm.requests().get(1))).startsWith("ERROR invalid input")
        .contains("summary");
  }

  @Test
  void aBlankSummaryIsRejected() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", finding("MISSING", "[]",
            "permit-rules#section-1-identity").replace("\"summary\":\"The documents disagree.\"", "\"summary\":\"   \""))))
        .thenRespond(ReviewerScripts.submitNothing());

    var report = harness(llm).review(packet, ReviewConfig.LLM_ONLY);

    assertThat(report.findings()).isEmpty();
    assertThat(ReviewerScripts.toolResultsText(llm.requests().get(1))).startsWith("ERROR invalid input")
        .contains("summary");
  }
}
