package org.enrollcheck.core.testkit;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.knowledge.GraphRow;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.api.EnrollCheckPlugin;

/** An in-memory store whose packet load can fail and whose graph queries can be slow, for fault tests. */
public final class DelegatingStore implements KnowledgeStore {

  private final InMemoryKnowledgeStore inner;
  private final boolean failLoad;
  private final Duration queryDelay;

  private DelegatingStore(EnrollCheckPlugin plugin, boolean failLoad, Duration queryDelay) {
    this.inner = new InMemoryKnowledgeStore(plugin);
    this.failLoad = failLoad;
    this.queryDelay = queryDelay;
  }

  public static java.util.function.Function<EnrollCheckPlugin, KnowledgeStore> failingLoad() {
    return p -> new DelegatingStore(p, true, Duration.ZERO);
  }

  public static java.util.function.Function<EnrollCheckPlugin, KnowledgeStore> slowQueries(Duration delay) {
    return p -> new DelegatingStore(p, false, delay);
  }

  @Override
  public List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds) {
    return inner.passagesFor(pluginId, requirementIds);
  }

  @Override
  public List<ScoredPassage> search(String pluginId, String text, int k) {
    return inner.search(pluginId, text, k);
  }

  @Override
  public List<ScoredPassage> neighbors(String pluginId, String chunkId) {
    return inner.neighbors(pluginId, chunkId);
  }

  @Override
  public void loadPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet, Set<String> applicable) {
    if (failLoad) {
      throw new IllegalStateException("scripted graph failure");
    }
    inner.loadPacket(orgId, packet, applicable);
  }

  @Override
  public List<GraphRow> query(NamedQuery query, Map<String, Object> params) {
    try {
      Thread.sleep(queryDelay.toMillis());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return inner.query(query, params);
  }
}
