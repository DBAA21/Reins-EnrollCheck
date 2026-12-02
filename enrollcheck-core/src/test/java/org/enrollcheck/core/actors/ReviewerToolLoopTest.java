package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import akka.pattern.StatusReply;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-09 and FR-10: the Reviewer's tool loop, schema validation and the single corrective retry. */
class ReviewerToolLoopTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  private final FakePlugin plugin = new FakePlugin();
  private final TestProbe<TrajectoryLogger.Command> log = testKit.createTestProbe();
  private final org.enrollcheck.core.model.Packet packet = TestPackets.missingIdProof();

  private ActorRef<ReviewerActor.Command> reviewer(FakeLlmClient llm) {
    var trajectory = new Trajectory(log.getRef(), "test");
    var retriever = testKit.spawn(RetrieverActor.create(plugin.id(), new InMemoryKnowledgeStore(plugin), trajectory));
    return testKit.spawn(ReviewerActor.supervised(plugin, llm, retriever, TestSettings.create(out), trajectory,
        java.time.Duration.ofMillis(10)));
  }

  private StatusReply<ReviewerActor.Proposals> propose(ActorRef<ReviewerActor.Command> reviewer) {
    TestProbe<StatusReply<ReviewerActor.Proposals>> probe = testKit.createTestProbe();
    reviewer.tell(new ReviewerActor.ProposeFindings(packet, java.util.Set.of("FP-01", "FP-03"), Map.of(), List.of(), List.of(),
        TestSettings.create(out).caps(), Usage.NONE, probe.getRef()));
    @SuppressWarnings("unchecked")
    StatusReply<ReviewerActor.Proposals> reply = probe.expectMessageClass(StatusReply.class);
    return reply;
  }

  private StatusReply<ReviewerActor.Extraction> extract(ActorRef<ReviewerActor.Command> reviewer) {
    TestProbe<StatusReply<ReviewerActor.Extraction>> probe = testKit.createTestProbe();
    reviewer.tell(new ReviewerActor.ExtractFields(packet, TestSettings.create(out).caps(), Usage.NONE, probe.getRef()));
    @SuppressWarnings("unchecked")
    StatusReply<ReviewerActor.Extraction> reply = probe.expectMessageClass(StatusReply.class);
    return reply;
  }

  @Test
  void searchResultsGoBackToTheModelThenFindingsAreSubmitted() {
    var llm = new FakeLlmClient()
        .thenRespond(ReviewerScripts.search("signed request form"))
        .thenRespond(ReviewerScripts.submitOneInconsistency("d1", "Holder: Alex Sample"));

    var reply = propose(reviewer(llm));

    assertThat(reply.isSuccess()).isTrue();
    assertThat(reply.getValue().findings()).singleElement().satisfies(f -> {
      assertThat(f.findingId()).isEqualTo("llm#1");
      assertThat(f.citations()).extracting(c -> c.section()).containsExactly("Section 3 Requests");
    });
    assertThat(reply.getValue().usage().llmCalls()).isEqualTo(2);
    assertThat(reply.getValue().usage().toolSteps()).isEqualTo(2);
    assertThat(ReviewerScripts.toolResultsText(llm.requests().get(1))).contains("permit-rules#section-3-requests");
  }

  @Test
  void invalidOutputIsRetriedOnceThenSucceeds() {
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", "{\"findings\":\"not a list\"}")))
        .thenRespond(ReviewerScripts.submitNothing());

    var reply = propose(reviewer(llm));

    assertThat(reply.isSuccess()).isTrue();
    assertThat(llm.callCount()).isEqualTo(2);
    String feedback = ReviewerScripts.toolResultsText(llm.requests().get(1));
    assertThat(feedback).startsWith("ERROR invalid input");
  }

  @Test
  void invalidOutputTwiceFailsTheStepWithAnErrorEvent() {
    var bad = "{\"summary\":\"s\",\"findings\":[{\"type\":\"INCONSISTENT\",\"requirementId\":\"FP-03\","
        + "\"description\":\"d\",\"evidence\":[{\"documentId\":\"d1\",\"page\":1,\"quote\":\"q\"}],\"citations\":[]}]}";
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", bad)))
        .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", bad)));

    var reply = propose(reviewer(llm));

    assertThat(reply.isError()).isTrue();
    assertThat(reply.getError()).isInstanceOfSatisfying(ReviewFailure.class,
        f -> assertThat(f.kind()).isEqualTo(ReviewFailure.Kind.INVALID_OUTPUT));
    assertThat(llm.callCount()).isEqualTo(2);
    var error = log.fishForMessage(java.time.Duration.ofSeconds(3), m ->
        m instanceof TrajectoryLogger.Log l && l.type() == EventType.ERROR
            ? akka.actor.testkit.typed.javadsl.FishingOutcomes.complete()
            : akka.actor.testkit.typed.javadsl.FishingOutcomes.continueAndIgnore());
    assertThat(((TrajectoryLogger.Log) error.get(error.size() - 1)).payload().get("cause").toString())
        .contains("INVALID_OUTPUT");
  }

  @Test
  void aFindingWithoutCitationOrEvidenceIsRejectedBySchema() {
    var noEvidence = "{\"summary\":\"s\",\"findings\":[{\"type\":\"INCONSISTENT\",\"requirementId\":\"FP-03\","
        + "\"description\":\"d\",\"evidence\":[],\"citations\":[\"permit-rules#section-3-requests\"]}]}";
    var wrongType = "{\"summary\":\"s\",\"findings\":[{\"type\":\"MISSING\",\"requirementId\":\"FP-03\","
        + "\"description\":\"d\",\"evidence\":[{\"documentId\":\"d1\",\"page\":1,\"quote\":\"q\"}],"
        + "\"citations\":[\"permit-rules#section-3-requests\"]}]}";
    var noRequirement = "{\"summary\":\"s\",\"findings\":[{\"type\":\"INCONSISTENT\",\"description\":\"d\","
        + "\"evidence\":[{\"documentId\":\"d1\",\"page\":1,\"quote\":\"q\"}],"
        + "\"citations\":[\"permit-rules#section-3-requests\"]}]}";
    for (String bad : List.of(noEvidence, wrongType, noRequirement)) {
      var llm = new FakeLlmClient()
          .thenRespond(FakeLlmClient.tools(toolUse("submit_findings", bad)))
          .thenRespond(ReviewerScripts.submitNothing());
      var reply = propose(reviewer(llm));
      assertThat(reply.isSuccess()).isTrue();
      assertThat(reply.getValue().findings()).as("rejected finding is not kept: %s", bad).isEmpty();
      assertThat(ReviewerScripts.toolResultsText(llm.requests().get(1))).startsWith("ERROR invalid input");
    }
  }

  @Test
  void endingTheTurnEarlyGetsOneReminder() {
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.endTurn("done?"))
        .thenRespond(ReviewerScripts.recordAll(packet));

    var reply = extract(reviewer(llm));

    assertThat(reply.isSuccess()).isTrue();
    assertThat(reply.getValue().documents()).containsKey("d1");
    var second = llm.requests().get(1).messages();
    assertThat(second.get(second.size() - 1).toString()).contains("You have not recorded these documents yet: [d1]");
  }

  @Test
  void refusalFailsTheRequest() {
    var llm = new FakeLlmClient()
        .thenRespond(FakeLlmClient.response(org.enrollcheck.core.llm.StopReason.REFUSAL));

    var reply = extract(reviewer(llm));

    assertThat(reply.isError()).isTrue();
    assertThat(reply.getError()).isInstanceOfSatisfying(ReviewFailure.class,
        f -> assertThat(f.kind()).isEqualTo(ReviewFailure.Kind.LLM_FAILED));
  }
}
