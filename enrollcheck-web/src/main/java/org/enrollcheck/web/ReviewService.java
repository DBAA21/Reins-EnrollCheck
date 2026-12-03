package org.enrollcheck.web;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.Props;
import akka.actor.typed.javadsl.AskPattern;
import akka.actor.typed.javadsl.Behaviors;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.actors.ReviewSystem;
import org.enrollcheck.core.actors.SessionDeps;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.llm.AnthropicLlmClient;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.llm.RetryingLlmClient;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Hosts the review system (D8: single-node cluster, Supervisor as cluster singleton) inside the web app, and
 * submits packets to it with AskPattern from outside the actors. Nothing here blocks: a submission returns a
 * CompletionStage that completes when the session's report is ready.
 *
 * <p>Retrieval uses the in-memory store.
 */
@Component
public class ReviewService implements DisposableBean {

  private final PluginRegistry registry;
  private final EnrollCheckSettings settings;
  private final ReviewSystem system;

  /** Decisions come from signed-in people through the web approver (FR-16, UI-08). */
  @Autowired
  public ReviewService(WebSettings web, WebApprover approver) {
    this(web, PluginRegistry.fromClasspath(), null, approver);
  }

  /** For tests: a given LLM client (null: from {@code enrollcheck.web.llm}) and approver. */
  ReviewService(WebSettings web, PluginRegistry registry, LlmClient llm, Approver approver) {
    Config config = ConfigFactory.load().withValue("enrollcheck.output-dir",
        ConfigValueFactory.fromAnyRef(web.dataDir().resolve("sessions").toAbsolutePath().toString()));
    this.registry = registry;
    this.settings = EnrollCheckSettings.from(config);
    LlmClient client = llm != null ? llm : client(web.llm(), settings);
    var deps = new SessionDeps(client, InMemoryKnowledgeStore::new, settings, Clock.systemUTC(), Duration.ofMillis(200));
    this.system = ReviewSystem.start("enrollcheck-web", config, registry, deps, approver);
  }

  private static LlmClient client(String choice, EnrollCheckSettings settings) {
    return switch (choice) {
      case "fake" -> new OfflineLlmClient();
      case "claude" -> {
        String key = System.getenv("ANTHROPIC_API_KEY");
        if (key == null || key.isBlank()) {
          throw new IllegalStateException(
              "enrollcheck.web.llm=claude needs ANTHROPIC_API_KEY in the environment; use fake to run offline");
        }
        yield new RetryingLlmClient(
            AnthropicLlmClient.fromEnv(settings.model(), settings.effort(), settings.requestTimeout()),
            settings.maxAttempts(), settings.retryBaseDelay());
      }
      default -> throw new IllegalStateException("enrollcheck.web.llm must be fake or claude, not " + choice);
    };
  }

  public PluginRegistry registry() {
    return registry;
  }

  public EnrollCheckSettings settings() {
    return settings;
  }

  /** Starts a full review (config 3). The stage completes with the report, or a rejection before any LLM call. */
  public CompletionStage<ReviewSupervisor.SubmitResult> submit(Packet packet) {
    return submit(packet, e -> { });
  }

  /**
   * As {@link #submit(Packet)}, and {@code onEvent} is called with every audit-log event of the session as it is
   * written (UI-04). It runs on an Akka thread, so it must not block. The listener actor stops when the review ends.
   */
  public CompletionStage<ReviewSupervisor.SubmitResult> submit(Packet packet, Consumer<TrajectoryEvent> onEvent) {
    var adapter = new CompletableFuture<ActorRef<TrajectoryEvent>>();
    ActorRef<Progress> listener = system.system().systemActorOf(progress(onEvent, adapter),
        "progress-" + UUID.randomUUID(), Props.empty());
    ActorRef<TrajectoryEvent> events;
    try {
      // The adapter is made in the listener's setup; this waits on the web thread, never an actor thread.
      events = adapter.get(10, TimeUnit.SECONDS);
    } catch (Exception e) {
      listener.tell(new Progress.Stop());
      return CompletableFuture.failedFuture(e);
    }
    return AskPattern.<ReviewSupervisor.Command, ReviewSupervisor.SubmitResult>ask(system.supervisor(),
            replyTo -> new ReviewSupervisor.SubmitPacket(packet, ReviewConfig.FULL, replyTo, events),
            reviewWait(packet), system.system().scheduler())
        .whenComplete((r, e) -> listener.tell(new Progress.Stop()));
  }

  /** The progress listener's protocol: an audit-log event from the session, or the end of the review. */
  sealed interface Progress {
    record Event(TrajectoryEvent event) implements Progress {}

    record Stop() implements Progress {}
  }

  private static Behavior<Progress> progress(Consumer<TrajectoryEvent> onEvent,
      CompletableFuture<ActorRef<TrajectoryEvent>> adapter) {
    return Behaviors.setup(ctx -> {
      adapter.complete(ctx.messageAdapter(TrajectoryEvent.class, Progress.Event::new));
      return Behaviors.receive(Progress.class)
          .onMessage(Progress.Event.class, m -> {
            onEvent.accept(m.event());
            return Behaviors.same();
          })
          .onMessage(Progress.Stop.class, m -> Behaviors.stopped())
          .build();
    });
  }

  /** Every step's timeout, the revision rounds and one approval wait per action type, plus a margin. */
  private Duration reviewWait(Packet packet) {
    int rounds = settings.maxReviseRounds();
    int approvals = registry.find(packet.pluginId()).map(p -> p.actionsRequiringApproval().size()).orElse(0);
    return settings.retrieverTimeout().plus(settings.reviewerTimeout().multipliedBy(2 + rounds))
        .plus(settings.judgeTimeout().multipliedBy(rounds + 1))
        .plus(settings.approvalTimeout().plus(settings.executionTimeout()).multipliedBy(Math.max(1, approvals)))
        .plusSeconds(30);
  }

  @Override
  public void destroy() throws Exception {
    system.shutdown(Duration.ofSeconds(30));
  }
}
