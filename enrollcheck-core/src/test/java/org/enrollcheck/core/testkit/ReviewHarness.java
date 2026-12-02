package org.enrollcheck.core.testkit;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import java.util.function.Function;
import org.enrollcheck.core.actors.JudgeActor;
import org.enrollcheck.core.actors.Trajectory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.actors.SessionDeps;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.util.Json;

/** Runs a whole review through a ReviewSupervisor with fakes, and reads back the trajectory. */
public final class ReviewHarness {

  private final ActorTestKit testKit;
  private final ActorRef<ReviewSupervisor.Command> supervisor;

  public ReviewHarness(ActorTestKit testKit, EnrollCheckPlugin plugin, LlmClient llm, Approver approver,
      EnrollCheckSettings settings) {
    this(testKit, plugin, llm, approver, settings, Clock.systemUTC(), JudgeActor::stub);
  }

  public ReviewHarness(ActorTestKit testKit, EnrollCheckPlugin plugin, LlmClient llm, Approver approver,
      EnrollCheckSettings settings, Clock clock, Function<Trajectory, Behavior<JudgeActor.Command>> judge) {
    this(testKit, plugin, llm, approver, settings, clock, judge, InMemoryKnowledgeStore::new);
  }

  /** With a custom knowledge store, e.g. one that fails or hangs. */
  public ReviewHarness(ActorTestKit testKit, EnrollCheckPlugin plugin, LlmClient llm, Approver approver,
      EnrollCheckSettings settings, Function<EnrollCheckPlugin, org.enrollcheck.core.knowledge.KnowledgeStore> store) {
    this(testKit, plugin, llm, approver, settings, Clock.systemUTC(), JudgeActor::stub, store);
  }

  public ReviewHarness(ActorTestKit testKit, EnrollCheckPlugin plugin, LlmClient llm, Approver approver,
      EnrollCheckSettings settings, Clock clock, Function<Trajectory, Behavior<JudgeActor.Command>> judge,
      Function<EnrollCheckPlugin, org.enrollcheck.core.knowledge.KnowledgeStore> store) {
    this(testKit, plugin, approver, new SessionDeps(llm, store, settings, clock, Duration.ofMillis(10), judge));
  }

  private ReviewHarness(ActorTestKit testKit, EnrollCheckPlugin plugin, Approver approver, SessionDeps deps) {
    this.testKit = testKit;
    this.supervisor = testKit.spawn(ReviewSupervisor.create(new PluginRegistry(List.of(plugin)), deps, approver));
  }

  /** With the real, supervised Judge on the same fake client as the Reviewer. */
  public static ReviewHarness withRealJudge(ActorTestKit testKit, EnrollCheckPlugin plugin, LlmClient llm,
      Approver approver, EnrollCheckSettings settings) {
    return new ReviewHarness(testKit, plugin, approver,
        new SessionDeps(llm, InMemoryKnowledgeStore::new, settings, Clock.systemUTC(), Duration.ofMillis(10)));
  }

  public ActorRef<ReviewSupervisor.Command> supervisor() {
    return supervisor;
  }

  public ReviewSupervisor.SubmitResult submit(Packet packet, Duration wait) {
    return submit(packet, org.enrollcheck.core.model.ReviewConfig.FULL, wait);
  }

  public ReviewSupervisor.SubmitResult submit(Packet packet, org.enrollcheck.core.model.ReviewConfig config,
      Duration wait) {
    var probe = testKit.<ReviewSupervisor.SubmitResult>createTestProbe();
    supervisor.tell(new ReviewSupervisor.SubmitPacket(packet, config, probe.getRef()));
    return probe.expectMessageClass(ReviewSupervisor.SubmitResult.class, wait);
  }

  public ReviewReport review(Packet packet) {
    return review(packet, org.enrollcheck.core.model.ReviewConfig.FULL);
  }

  public ReviewReport review(Packet packet, org.enrollcheck.core.model.ReviewConfig config) {
    var result = submit(packet, config, Duration.ofSeconds(10));
    if (result instanceof ReviewSupervisor.ReviewDone done) {
      return done.report();
    }
    throw new AssertionError("expected ReviewDone, got " + result);
  }

  public int activeSessions() {
    var probe = testKit.<Integer>createTestProbe();
    supervisor.tell(new ReviewSupervisor.ActiveSessions(probe.getRef()));
    return probe.receiveMessage();
  }

  public static List<TrajectoryEvent> trajectory(ReviewReport report) throws IOException {
    return Files.readAllLines(Path.of(report.trajectoryPath())).stream()
        .map(line -> {
          try {
            return Json.mapper().readValue(line, TrajectoryEvent.class);
          } catch (IOException e) {
            throw new AssertionError("trajectory line is not valid JSON: " + line, e);
          }
        })
        .toList();
  }

  public static List<EventType> eventTypes(ReviewReport report) throws IOException {
    return trajectory(report).stream().map(TrajectoryEvent::eventType).toList();
  }
}
