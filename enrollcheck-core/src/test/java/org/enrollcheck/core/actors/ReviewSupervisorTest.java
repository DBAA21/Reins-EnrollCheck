package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import java.time.Duration;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-02: an unknown pluginId fails fast, with no session and no LLM call. */
class ReviewSupervisorTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  @Test
  void unknownPluginIsRejected() {
    var llm = new FakeLlmClient();
    var harness = new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out));

    var result = harness.submit(TestPackets.packet("p").plugin("no-such-plugin").build(), Duration.ofSeconds(3));

    assertThat(result).isInstanceOfSatisfying(ReviewSupervisor.Rejected.class,
        r -> assertThat(r.reason()).contains("unknown pluginId 'no-such-plugin'").contains("fake-permit"));
    assertThat(harness.activeSessions()).isZero();
    assertThat(llm.callCount()).isZero();
  }
}
