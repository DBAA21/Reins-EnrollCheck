package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.pattern.StatusReply;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.knowledge.GraphRow;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.KnowledgeScope;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** KL-03: Retrieve adds the session's policy passages; the snapshot filter drops everything else. */
class RetrieverActorTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  static final OrgId ORG = OrgId.random();
  static final Passage FORM = new Passage("policy:doc-1#1", "Forms", "The request form is signed in blue ink.", "Rules");
  static final Passage LEAK = new Passage("policy:doc-9#1", "Other", "Another organization's request form rule.");

  final TestProbe<TrajectoryLogger.Command> log = testKit.createTestProbe();
  final Trajectory trajectory = new Trajectory(log.getRef(), "retriever");
  final org.enrollcheck.api.EnrollCheckPlugin scoped = ScopedPlugin.of(new FakePlugin(), ORG, OrgKnowledge.of(ORG, FakePlugin.ID, List.of(FORM)));

  /** A store that, wrongly, also returns another organization's passage: the retriever must still drop it. */
  static final class LeakyStore implements KnowledgeStore {
    final KnowledgeStore inner;
    final List<KnowledgeScope> scopes = new ArrayList<>();

    LeakyStore(KnowledgeStore inner) {
      this.inner = inner;
    }

    @Override
    public List<ScoredPassage> passagesFor(String pluginId, Set<String> ids) {
      return inner.passagesFor(pluginId, ids);
    }

    @Override
    public List<ScoredPassage> search(String pluginId, String text, int k) {
      return plusLeak(inner.search(pluginId, text, k));
    }

    @Override
    public List<ScoredPassage> search(KnowledgeScope scope, String pluginId, String text, int k) {
      scopes.add(scope);
      return plusLeak(inner.search(scope, pluginId, text, k));
    }

    @Override
    public List<ScoredPassage> searchPolicies(KnowledgeScope scope, String pluginId, String text, int k) {
      scopes.add(scope);
      return plusLeak(inner.searchPolicies(scope, pluginId, text, k));
    }

    @Override
    public List<ScoredPassage> policiesFor(KnowledgeScope scope, String pluginId, Set<String> ids, int k) {
      scopes.add(scope);
      return plusLeak(inner.policiesFor(scope, pluginId, ids, k));
    }

    private static List<ScoredPassage> plusLeak(List<ScoredPassage> hits) {
      List<ScoredPassage> out = new ArrayList<>(hits);
      out.add(0, new ScoredPassage(LEAK, 9.0));
      return out;
    }

    @Override
    public List<ScoredPassage> neighbors(String pluginId, String chunkId) {
      return List.of();
    }

    @Override
    public void loadPacket(OrgId orgId, Packet packet, Set<String> applicable) {}

    @Override
    public List<GraphRow> query(NamedQuery query, Map<String, Object> params) {
      return List.of();
    }
  }

  private List<String> ask(akka.actor.typed.ActorRef<RetrieverActor.Command> retriever,
      java.util.function.Function<akka.actor.typed.ActorRef<StatusReply<RetrieverActor.Passages>>, RetrieverActor.Command> msg) {
    TestProbe<StatusReply<RetrieverActor.Passages>> probe = testKit.createTestProbe();
    retriever.tell(msg.apply(probe.getRef()));
    @SuppressWarnings("unchecked")
    StatusReply<RetrieverActor.Passages> reply = probe.expectMessageClass(StatusReply.class);
    assertThat(reply.isSuccess()).isTrue();
    return reply.getValue().hits().stream().map(h -> h.passage().chunkId()).toList();
  }

  @Test
  @SuppressWarnings("unchecked")
  void retrieveAddsTheSessionsPolicyPassagesAndLogsThem() {
    var store = new LeakyStore(new InMemoryKnowledgeStore(scoped));
    var retriever = testKit.spawn(RetrieverActor.create(ScopedPlugin.scopeOf(ORG, scoped), FakePlugin.ID, store,
        trajectory));
    var ids = ask(retriever, r -> new RetrieverActor.Retrieve(Set.of("FP-03"), r));
    assertThat(ids).containsExactly("permit-rules#section-3-requests", FORM.chunkId());
    assertThat(store.scopes).allSatisfy(s -> assertThat(s.orgId()).isEqualTo(ORG));
    var event = log.expectMessageClass(TrajectoryLogger.Log.class);
    assertThat(event.type()).isEqualTo(EventType.RETRIEVAL);
    assertThat((List<Object>) event.payload().get("chunkIds")).containsExactly("permit-rules#section-3-requests",
        FORM.chunkId());
  }

  @Test
  void searchCoversSharedAndOwnAndDropsHitsOutsideTheSnapshot() {
    var store = new LeakyStore(new InMemoryKnowledgeStore(scoped));
    var retriever = testKit.spawn(RetrieverActor.create(ScopedPlugin.scopeOf(ORG, scoped), FakePlugin.ID, store,
        trajectory));
    var ids = ask(retriever, r -> new RetrieverActor.Search("request form signed", 5, r));
    assertThat(ids).contains("permit-rules#section-3-requests", FORM.chunkId()).doesNotContain(LEAK.chunkId());
  }

  @Test
  void withoutPoliciesNoPolicyIsSearchedAndNoneGetsThrough() {
    var plain = new FakePlugin();
    var store = new LeakyStore(new InMemoryKnowledgeStore(plain));
    var retriever = testKit.spawn(RetrieverActor.create(OrgId.DEVELOPER, FakePlugin.ID, store, trajectory));
    assertThat(ask(retriever, r -> new RetrieverActor.Retrieve(Set.of("FP-03"), r)))
        .containsExactly("permit-rules#section-3-requests");
    assertThat(ask(retriever, r -> new RetrieverActor.Search("request form signed", 5, r)))
        .isNotEmpty().doesNotContain(LEAK.chunkId());
    assertThat(store.scopes).as("no policy call without policies in scope").isEmpty();
  }
}
