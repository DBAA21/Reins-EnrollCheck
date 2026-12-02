package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.DispatcherSelector;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.pattern.StatusReply;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.core.model.EventType;

/**
 * Retrieves regulation passages for one session (FR-08). Store calls run on the blocking dispatcher
 * and come back through pipeToSelf, so this actor never blocks (NFR-05). Every retrieval logs its
 * query, chunk IDs and scores.
 */
public final class RetrieverActor {

  public sealed interface Command {}

  /** The passages cited by the given requirements. */
  public record Retrieve(Set<String> requirementIds, ActorRef<StatusReply<Passages>> replyTo) implements Command {
    public Retrieve {
      requirementIds = Set.copyOf(requirementIds);
    }
  }

  /** Top-k passages for free text. */
  public record Search(String query, int k, ActorRef<StatusReply<Passages>> replyTo) implements Command {}

  private record Answered(String query, List<ScoredPassage> hits, Throwable error, ActorRef<StatusReply<Passages>> replyTo)
      implements Command {
    Answered {
      hits = hits == null ? null : List.copyOf(hits);
    }
  }

  public record Passages(List<ScoredPassage> hits) {
    public Passages {
      hits = List.copyOf(hits);
    }
  }

  public static Behavior<Command> create(String pluginId, KnowledgeStore store, Trajectory trajectory) {
    return Behaviors.setup(ctx -> {
      Executor blocking = ctx.getSystem().dispatchers()
          .lookup(DispatcherSelector.fromConfig(EnrollCheckSettings.BLOCKING_DISPATCHER));
      return Behaviors.receive(Command.class)
          .onMessage(Retrieve.class, m -> run(ctx, blocking, "requirements:" + String.join(",", m.requirementIds()),
              () -> store.passagesFor(pluginId, m.requirementIds()), m.replyTo()))
          .onMessage(Search.class, m -> run(ctx, blocking, m.query(),
              () -> store.search(pluginId, m.query(), m.k()), m.replyTo()))
          .onMessage(Answered.class, m -> answered(m, trajectory))
          .build();
    });
  }

  private static Behavior<Command> run(
      ActorContext<Command> ctx, Executor blocking, String query, Supplier<List<ScoredPassage>> call,
      ActorRef<StatusReply<Passages>> replyTo) {
    ctx.pipeToSelf(CompletableFuture.supplyAsync(call, blocking), (hits, err) -> new Answered(query, hits, err, replyTo));
    return Behaviors.same();
  }

  private static Behavior<Command> answered(Answered m, Trajectory trajectory) {
    if (m.error() != null) {
      trajectory.log(EventType.ERROR, Map.of("step", "retrieval", "query", m.query(), "cause", String.valueOf(m.error())));
      m.replyTo().tell(StatusReply.error(m.error()));
      return Behaviors.same();
    }
    Map<String, Object> scores = new LinkedHashMap<>();
    m.hits().forEach(h -> scores.put(h.passage().chunkId(), h.score()));
    trajectory.log(EventType.RETRIEVAL, Map.of(
        "query", m.query(),
        "chunkIds", m.hits().stream().map(h -> h.passage().chunkId()).toList(),
        "scores", scores));
    m.replyTo().tell(StatusReply.success(new Passages(m.hits())));
    return Behaviors.same();
  }

  private RetrieverActor() {}
}
