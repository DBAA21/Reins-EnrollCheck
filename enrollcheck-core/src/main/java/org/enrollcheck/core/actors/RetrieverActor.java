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
import org.enrollcheck.core.knowledge.GraphRow;
import org.enrollcheck.core.knowledge.KnowledgeScope;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.core.model.EventType;

/**
 * Retrieves regulation passages and graph facts for one session (FR-08). Store calls run on the
 * blocking dispatcher and come back through pipeToSelf, so this actor never blocks (NFR-05). Every
 * retrieval logs its query, chunk IDs and scores; every graph call logs its query name, parameters
 * and row count.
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

  /** Writes the packet and its SUBJECT_TO edges to the graph (KR-06). */
  public record LoadPacket(Packet packet, Set<String> applicable, ActorRef<StatusReply<akka.Done>> replyTo)
      implements Command {
    public LoadPacket {
      applicable = Set.copyOf(applicable);
    }
  }

  /** One tool-visible named query (KR-07); every parameter is filled in by code. */
  public record GraphQuery(NamedQuery query, Map<String, Object> params, ActorRef<StatusReply<GraphRows>> replyTo)
      implements Command {
    public GraphQuery {
      params = Map.copyOf(params);
    }
  }

  public record GraphRows(List<GraphRow> rows) {
    public GraphRows {
      rows = List.copyOf(rows);
    }
  }

  private record Loaded(String packetId, Throwable error, ActorRef<StatusReply<akka.Done>> replyTo) implements Command {}

  private record Queried(NamedQuery query, Map<String, Object> params, List<GraphRow> rows, Throwable error,
      ActorRef<StatusReply<GraphRows>> replyTo) implements Command {}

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

  /** For tools without organizations: the CLI, the evaluation harness, tests. */
  public static Behavior<Command> create(String pluginId, KnowledgeStore store, Trajectory trajectory) {
    return create(org.enrollcheck.core.store.OrgId.DEVELOPER, pluginId, store, trajectory);
  }

  /**
   * One session's retriever. Its organization is fixed here, from the session (TI-04, KR-07): the graph load and every
   * packet query carry it, and nothing the Reviewer sends can change it.
   */
  public static Behavior<Command> create(org.enrollcheck.core.store.OrgId orgId, String pluginId, KnowledgeStore store,
      Trajectory trajectory) {
    return create(KnowledgeScope.none(orgId), pluginId, store, trajectory);
  }

  /**
   * One session's retriever with its knowledge scope (KL-03): the organization and the policy passage ids of the
   * session's snapshot, both fixed here. With policies in scope, Retrieve adds the top {@link #POLICY_PASSAGES} policy
   * passages for the requirements, and Search covers the shared regulations and the organization's own policies.
   * Any organization hit outside the snapshot is dropped, whatever the store returns.
   */
  public static Behavior<Command> create(KnowledgeScope scope, String pluginId, KnowledgeStore store,
      Trajectory trajectory) {
    org.enrollcheck.core.store.OrgId orgId = scope.orgId();
    return Behaviors.setup(ctx -> {
      Executor blocking = ctx.getSystem().dispatchers()
          .lookup(DispatcherSelector.fromConfig(EnrollCheckSettings.BLOCKING_DISPATCHER));
      int policyK = policyPassages(ctx.getSystem().settings().config());
      return Behaviors.receive(Command.class)
          .onMessage(Retrieve.class, m -> run(ctx, blocking, "requirements:" + String.join(",", m.requirementIds()),
              () -> retrieve(scope, pluginId, store, m.requirementIds(), policyK), m.replyTo()))
          .onMessage(Search.class, m -> run(ctx, blocking, m.query(),
              () -> inScope(scope, scope.hasPolicies() ? store.search(scope, pluginId, m.query(), m.k())
                  : store.search(pluginId, m.query(), m.k())), m.replyTo()))
          .onMessage(Answered.class, m -> answered(m, trajectory))
          .onMessage(LoadPacket.class, m -> {
            ctx.pipeToSelf(CompletableFuture.runAsync(() -> store.loadPacket(orgId, m.packet(), m.applicable()),
                blocking),
                (ok, err) -> new Loaded(m.packet().packetId(), err, m.replyTo()));
            return Behaviors.same();
          })
          .onMessage(Loaded.class, m -> {
            if (m.error() != null) {
              trajectory.log(EventType.ERROR, Map.of("step", "graph load", "packetId", m.packetId(),
                  "cause", String.valueOf(cause(m.error()))));
              m.replyTo().tell(StatusReply.error(cause(m.error())));
            } else {
              trajectory.log(EventType.GRAPH_LOADED, Map.of("query", NamedQuery.LOAD_PACKET.name(),
                  "packetId", m.packetId()));
              m.replyTo().tell(StatusReply.success(akka.Done.getInstance()));
            }
            return Behaviors.same();
          })
          .onMessage(GraphQuery.class, m -> {
            Map<String, Object> params = new java.util.LinkedHashMap<>(m.params());
            if (m.query().params().contains("orgId")) {
              // The session's organization, always: a caller can't pick another one.
              params.put("orgId", orgId.toString());
            }
            ctx.pipeToSelf(CompletableFuture.supplyAsync(() -> store.query(m.query(), params), blocking),
                (rows, err) -> new Queried(m.query(), m.params(), rows, err, m.replyTo()));
            return Behaviors.same();
          })
          .onMessage(Queried.class, m -> {
            if (m.error() != null) {
              trajectory.log(EventType.ERROR, Map.of("step", "graph query", "query", m.query().name(),
                  "cause", String.valueOf(cause(m.error()))));
              m.replyTo().tell(StatusReply.error(cause(m.error())));
            } else {
              trajectory.log(EventType.RETRIEVAL, Map.of("query", m.query().name(), "params", m.params(),
                  "rows", m.rows().size()));
              m.replyTo().tell(StatusReply.success(new GraphRows(m.rows())));
            }
            return Behaviors.same();
          })
          .build();
    });
  }

  /**
   * Organization policy passages a review's retrieval step adds (KL-03; plan: top 4 + the search tool), unless the
   * actor system's config sets {@code enrollcheck.knowledge.policy-passages-per-review}.
   */
  public static final int POLICY_PASSAGES = 4;

  static int policyPassages(com.typesafe.config.Config config) {
    String path = "enrollcheck.knowledge.policy-passages-per-review";
    return config.hasPath(path) ? Math.max(0, config.getInt(path)) : POLICY_PASSAGES;
  }

  /** The requirements' cited regulation passages, then, with policies in scope, the top policy passages for them. */
  private static List<ScoredPassage> retrieve(KnowledgeScope scope, String pluginId, KnowledgeStore store,
      Set<String> requirementIds, int policyK) {
    List<ScoredPassage> cited = store.passagesFor(pluginId, requirementIds);
    if (!scope.hasPolicies() || policyK == 0) {
      return inScope(scope, cited);
    }
    List<ScoredPassage> out = new java.util.ArrayList<>(cited);
    out.addAll(store.policiesFor(scope, pluginId, requirementIds, policyK).stream()
        .filter(h -> org.enrollcheck.core.knowledge.PassageScope.of(h.passage().chunkId())
            == org.enrollcheck.core.knowledge.PassageScope.ORG)
        .limit(policyK).toList());
    return inScope(scope, out);
  }

  /** The snapshot filter: drops any organization hit that is not in the session's snapshot. */
  private static List<ScoredPassage> inScope(KnowledgeScope scope, List<ScoredPassage> hits) {
    return hits.stream().filter(h -> scope.allows(h.passage().chunkId())).toList();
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

  private static Throwable cause(Throwable t) {
    return t instanceof java.util.concurrent.CompletionException && t.getCause() != null ? t.getCause() : t;
  }

  private RetrieverActor() {}
}
