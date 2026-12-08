package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.List;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.llm.LlmMessage;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.llm.ToolDef;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.JudgeScripts;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * NFR-07: with no organization knowledge, every prompt the Reviewer and the Judge send is byte-identical to the
 * prompts before organization knowledge existed, so CLI and evaluation prompt hashes don't move. The expected hashes
 * were recorded on the code before the change (main @ bae495a). Tool results are left out: their JSON key order comes
 * from {@code Map.of}, which varies between JVM runs.
 */
class PromptByteIdentityTest {

  /** System prompts, user texts and tool definitions of a FULL review with one revise round, before M4-B1. */
  static final String FULL_BEFORE = "89ca27b5b99b31cc05d1ada47643150d9472b04039440b189e32d0f6768c535f";
  /** The same for a GROUNDED review (config 2). */
  static final String GROUNDED_BEFORE = "9606a61898114c440c7a658f37d4fab02d028bbbd65cc1ce7a867b733790de9b";
  /** The same for the LLM_ONLY baseline (config 1). */
  static final String BASELINE_BEFORE = "1ce26cd3e3257ea8363a4279de1a26e8ff59ec6938b05dc1e078c95f34288a6e";
  /** A FULL review with one organization policy passage (line B), before line R. */
  static final String WITH_POLICIES_BEFORE = "f699c8ef038daaf7630d8659fd62811a191533227e08fcc34299dc7dd3faead9";

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  final Packet packet = TestPackets.missingIdProof();

  @Test
  void withoutOrganizationKnowledgeEveryPromptIsUnchanged() throws Exception {
    assertThat(hash(ReviewConfig.FULL, null)).isEqualTo(FULL_BEFORE);
    assertThat(hash(ReviewConfig.GROUNDED, null)).isEqualTo(GROUNDED_BEFORE);
    assertThat(hash(ReviewConfig.LLM_ONLY, null)).isEqualTo(BASELINE_BEFORE);
  }

  @Test
  void anEmptySnapshotOfAnOrganizationChangesNothing() throws Exception {
    assertThat(hash(ReviewConfig.FULL, OrgKnowledge.NONE)).isEqualTo(FULL_BEFORE);
    assertThat(hash(ReviewConfig.GROUNDED, OrgKnowledge.NONE)).isEqualTo(GROUNDED_BEFORE);
  }

  @Test
  void aSnapshotWithPoliciesDoesChangeThePrompts() throws Exception {
    var org = OrgId.random();
    var knowledge = OrgKnowledge.of(org, FakePlugin.ID, List.of(
        new Passage("policy:doc-1#1", "Forms", "The request form is signed by the holder.", "Rules")));
    assertThat(hash(ReviewConfig.FULL, knowledge, org)).isNotEqualTo(FULL_BEFORE);
  }

  /**
   * Review M7 (line R): with organization policies and no requirement changes, the prompts are line B's, byte for
   * byte. Recorded on main @ 6e8641f, before line R.
   */
  @Test
  void policiesWithoutRequirementChangesKeepLineBsPrompts() throws Exception {
    var org = OrgId.random();
    var knowledge = OrgKnowledge.of(org, FakePlugin.ID, List.of(
        new Passage("policy:doc-1#1", "Forms", "The request form is signed by the holder.", "Rules")));
    assertThat(hash(ReviewConfig.FULL, knowledge, org)).isEqualTo(WITH_POLICIES_BEFORE);
    assertThat(hash(ReviewConfig.FULL, knowledge, org, OrgRequirements.NONE)).isEqualTo(WITH_POLICIES_BEFORE);
  }

  /** The FULL run really covers the Reviewer's three steps and the Judge, so the hash covers their prompts. */
  @Test
  void theFullRunCoversEveryPromptKind() throws Exception {
    hash(ReviewConfig.FULL, null);
    assertThat(lastRun.requests()).extracting(LlmRequest::purpose).contains(Purpose.REVIEWER_EXTRACT,
        Purpose.REVIEWER_PROPOSE, Purpose.JUDGE, Purpose.REVIEWER_REVISE);
  }

  private FakeLlmClient lastRun;

  String hash(ReviewConfig config, OrgKnowledge knowledge) throws Exception {
    return hash(config, knowledge, OrgId.random());
  }

  /**
   * Runs one review and hashes what the model was sent. {@code knowledge} null: submitted the CLI way, without an
   * organization; otherwise for {@code org} with that snapshot.
   */
  String hash(ReviewConfig config, OrgKnowledge knowledge, OrgId org) throws Exception {
    return hash(config, knowledge, org, null);
  }

  /** As above; with {@code requirements} not null, submitted through the named factory with that snapshot. */
  String hash(ReviewConfig config, OrgKnowledge knowledge, OrgId org, OrgRequirements requirements) throws Exception {
    AtomicInteger judgeCalls = new AtomicInteger();
    FakeLlmClient llm = ReviewerScripts.happyPath(packet, req -> judgeCalls.incrementAndGet() == 1
        ? JudgeScripts.answer(req, id -> id.startsWith("llm#") ? "REJECTED" : "VERIFIED")
        : JudgeScripts.verifyAll(req));
    if (config == ReviewConfig.LLM_ONLY) {
      llm = new FakeLlmClient().otherwise(req -> ReviewerScripts.submitNothing());
    }
    var harness = ReviewHarness.withRealJudge(testKit, new FakePlugin(), llm, ScriptedApprover.approving(),
        TestSettings.create(out));
    if (knowledge == null) {
      harness.review(packet, config);
    } else {
      var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
      harness.supervisor().tell(requirements == null
          ? new ReviewSupervisor.SubmitPacket(org, packet, config, probe.getRef(), null, knowledge)
          : ReviewSupervisor.SubmitPacket.of(org, packet, config, probe.getRef()).withKnowledge(knowledge)
              .withRequirements(requirements));
      assertThat(probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, java.time.Duration.ofSeconds(10)))
          .isInstanceOf(ReviewSupervisor.ReviewDone.class);
    }
    lastRun = llm;
    return digest(llm);
  }

  static String digest(FakeLlmClient llm) throws Exception {
    MessageDigest sha = MessageDigest.getInstance("SHA-256");
    StringBuilder sb = new StringBuilder();
    for (LlmRequest r : llm.requests()) {
      sb.append("=== ").append(r.purpose()).append('\n').append(r.system()).append('\n');
      for (LlmMessage m : r.messages()) {
        if (m instanceof LlmMessage.User u && u.text() != null) {
          sb.append("--- user\n").append(u.text()).append('\n');
        }
      }
      for (ToolDef t : r.tools()) {
        sb.append("--- tool ").append(t.name()).append('\n').append(t.description()).append('\n')
            .append(t.inputSchema().toString()).append('\n');
      }
    }
    return HexFormat.of().formatHex(sha.digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
  }
}
