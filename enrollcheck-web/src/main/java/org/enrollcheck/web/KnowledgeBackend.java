package org.enrollcheck.web;

import java.util.function.Function;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.core.knowledge.IngestStatus;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.InMemoryPolicyIndex;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.knowledge.PolicyIndex;

/**
 * Where reviews search and where organization policies are indexed ({@code enrollcheck.web.knowledge}): {@code memory}
 * (the test profile: the plugin's corpus and the review's policy snapshot in memory) or {@code neo4j} (local and prod:
 * the ingested shared regulations and the organizations' policy chunks). The web app only reads the shared corpus;
 * the ingest command writes it (KR-05).
 *
 * @param stores the knowledge store of one session's plugin
 * @param policies where the policy indexer writes an organization's chunks
 * @param ingest whether a plugin's shared regulations are there
 * @param resources what to release at shutdown
 * @param graph an organization's nodes, for deleting it (DR-16)
 */
public record KnowledgeBackend(String name, Function<EnrollCheckPlugin, KnowledgeStore> stores, PolicyIndex policies,
    Function<EnrollCheckPlugin, IngestStatus> ingest, AutoCloseable resources,
    org.enrollcheck.core.offboarding.OrgGraph graph) implements AutoCloseable {

  /** Without a graph of its own: the policy index is the organization's graph when it is one (memory). */
  public KnowledgeBackend(String name, Function<EnrollCheckPlugin, KnowledgeStore> stores, PolicyIndex policies,
      Function<EnrollCheckPlugin, IngestStatus> ingest, AutoCloseable resources) {
    this(name, stores, policies, ingest, resources, policies instanceof org.enrollcheck.core.offboarding.OrgGraph g
        ? g : new org.enrollcheck.core.offboarding.OrgGraph() {
          @Override
          public long deleteBatch(org.enrollcheck.core.store.OrgId orgId, int limit) {
            throw new UnsupportedOperationException("this knowledge backend can't delete an organization");
          }

          @Override
          public long remaining(org.enrollcheck.core.store.OrgId orgId) {
            throw new UnsupportedOperationException("this knowledge backend can't delete an organization");
          }
        });
  }

  /** In memory: a plugin's corpus is always there, as it is part of the plugin. */
  public static KnowledgeBackend memory() {
    InMemoryPolicyIndex index = new InMemoryPolicyIndex();
    return new KnowledgeBackend("memory", InMemoryKnowledgeStore::new, index,
        p -> new IngestStatus(p.corpus().passages().size(), p.corpus().passages().size()), () -> { }, index);
  }

  @Override
  public void close() throws Exception {
    resources.close();
  }
}
