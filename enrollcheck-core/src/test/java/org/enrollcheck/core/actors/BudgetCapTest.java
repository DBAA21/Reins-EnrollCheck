package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** NFR-06: hitting the call, tool-step or cost cap ends the session with BUDGET_EXCEEDED. */
class BudgetCapTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  private ReviewReport run(String cap) {
    var packet = TestPackets.complete();
    var llm = ReviewerScripts.happyPath(packet);
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out, cap));
    return harness.review(packet);
  }

  private static void assertBudgetExceeded(ReviewReport report, String capName) throws Exception {
    assertThat(report.status()).isEqualTo(SessionStatus.BUDGET_EXCEEDED);
    assertThat(report.error()).contains(capName);
    assertThat(ReviewHarness.eventTypes(report)).contains(EventType.BUDGET_EXCEEDED);
  }

  @Test
  void llmCallCap() throws Exception {
    var report = run("caps.llm-calls = 1");
    assertBudgetExceeded(report, "llm-calls");
    assertThat(report.usage().llmCalls()).isEqualTo(1);
  }

  @Test
  void toolStepCap() throws Exception {
    // Extraction records two documents in one response: two tool steps.
    var report = run("caps.tool-steps = 2");
    assertBudgetExceeded(report, "tool-steps");
    assertThat(report.usage().toolSteps()).isEqualTo(2);
  }

  @Test
  void costCap() throws Exception {
    // One fake call costs 100 in x $4/M + 50 out x $20/M = $0.0014.
    var report = run("caps.cost-usd = 0.001");
    assertBudgetExceeded(report, "cost-usd");
    assertThat(report.usage().costUsd()).isEqualTo(0.0014, org.assertj.core.data.Offset.offset(1e-9));
  }

  @Test
  void defaultCapsAreNotHitByANormalReview() {
    var report = run("");
    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
  }
}
