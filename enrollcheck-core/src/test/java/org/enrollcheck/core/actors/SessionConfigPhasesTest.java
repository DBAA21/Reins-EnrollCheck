package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.llm.ToolDef;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.core.model.FindingStatus;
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

/** Each evaluation configuration walks its own phases (SPEC section 9, behavior switching). */
class SessionConfigPhasesTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  static final String BASELINE_MISSING = """
      {"summary":"proof of identity missing","findings":[{"type":"MISSING","requirementId":"FP-01",
        "summary":"The documents disagree.","description":"No proof of identity in the packet","evidence":[],
        "citations":["permit-rules#section-1-identity"]}]}""";

  private ReviewHarness harness(FakeLlmClient llm) {
    return new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));
  }

  @Test
  void llmOnlyIsOneBaselineLoopWithNoRulesRetrievalOrVerification() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = new FakeLlmClient().thenRespond(FakeLlmClient.tools(toolUse("submit_findings", BASELINE_MISSING)));

    var report = harness(llm).review(packet, ReviewConfig.LLM_ONLY);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.origin()).isEqualTo(Origin.LLM);
      assertThat(f.status()).isEqualTo(FindingStatus.PROPOSED);
      assertThat(f.evidence()).containsExactly(Evidence.absence(java.util.List.of("d1")));
    });
    assertThat(report.actions()).isEmpty();

    var types = ReviewHarness.eventTypes(report);
    assertThat(types).doesNotContain(EventType.GRAPH_LOADED, EventType.RETRIEVAL, EventType.RULE_RESULT,
        EventType.VERDICT, EventType.ACTION_PROPOSED, EventType.APPROVAL_REQUESTED);
    // FR-20: LLM_REQUEST events equal calls made.
    assertThat(types.stream().filter(t -> t == EventType.LLM_REQUEST).count()).isEqualTo(llm.callCount()).isEqualTo(1);

    var request = llm.requests().get(0);
    assertThat(request.purpose()).isEqualTo(Purpose.BASELINE);
    assertThat(request.tools()).extracting(ToolDef::name).containsExactly("submit_findings");
    assertThat(request.tools().get(0).inputSchema().at("/properties/findings/items/properties/type/enum").toString())
        .contains("MISSING", "EXPIRED", "LATE", "UNSIGNED", "INCONSISTENT");
    var user = ((org.enrollcheck.core.llm.LlmMessage.User) request.messages().get(0)).text();
    assertThat(user).contains("FP-01: Proof of identity on file")
        .contains("Citations: permit-rules#section-1-identity (Section 1 Identity)")
        .contains("Holder: Alex Sample")
        .doesNotContain("FP-02");                       // not applicable to this applicant (FR-05)

    var started = ReviewHarness.trajectory(report).get(0);
    assertThat(started.payload()).containsEntry("config", "LLM_ONLY");
  }

  @Test
  void groundedRunsRulesAndToolsButNoJudgeOrActions() throws Exception {
    var packet = TestPackets.missingIdProof();
    var llm = ReviewerScripts.happyPath(packet);

    var report = harness(llm).review(packet, ReviewConfig.GROUNDED);

    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).extracting(f -> f.type(), f -> f.origin()).containsExactly(
        org.assertj.core.groups.Tuple.tuple(FindingType.MISSING, Origin.RULE),
        org.assertj.core.groups.Tuple.tuple(FindingType.INCONSISTENT, Origin.LLM));
    assertThat(report.findings()).allSatisfy(f -> assertThat(f.status()).isEqualTo(FindingStatus.PROPOSED));
    assertThat(report.actions()).isEmpty();

    var types = ReviewHarness.eventTypes(report);
    assertThat(types).contains(EventType.GRAPH_LOADED, EventType.RETRIEVAL, EventType.RULE_RESULT,
        EventType.FINDING_PROPOSED);
    assertThat(types).doesNotContain(EventType.VERDICT, EventType.ACTION_PROPOSED, EventType.APPROVAL_REQUESTED);
    assertThat(types.stream().filter(t -> t == EventType.LLM_REQUEST).count()).isEqualTo(llm.callCount());

    var propose = llm.requests().stream().filter(r -> r.purpose() == Purpose.REVIEWER_PROPOSE).findFirst().orElseThrow();
    // SPEC v0.2 FR-11: the deterministic checks are a Reviewer tool too (reopened M2).
    assertThat(propose.tools()).extracting(ToolDef::name).containsExactly("check_requirement",
        "search_regulations", "missing_documents", "requirements_for", "citations_for", "submit_findings");
    assertThat(propose.system()).contains("missing_documents");
  }

  @Test
  void fullStillVerifiesAndProposesActions() throws Exception {
    var packet = TestPackets.missingIdProof();
    var report = harness(ReviewerScripts.happyPath(packet)).review(packet, ReviewConfig.FULL);
    assertThat(report.findings()).allSatisfy(f -> assertThat(f.status()).isEqualTo(FindingStatus.VERIFIED));
    assertThat(report.actions()).isNotEmpty();
    assertThat(ReviewHarness.eventTypes(report)).contains(EventType.GRAPH_LOADED, EventType.VERDICT);
  }
}
