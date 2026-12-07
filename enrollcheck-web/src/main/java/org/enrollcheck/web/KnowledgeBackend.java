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
 */
public record KnowledgeBackend(String name, Function<EnrollCheckPlugin, KnowledgeStore> stores, PolicyIndex policies,
    Function<EnrollCheckPlugin, IngestStatus> ingest, AutoCloseable resources) implements AutoCloseable {

  /** In memory: a plugin's corpus is always there, as it is part of the plugin. */
  public static KnowledgeBackend memory() {
    return new KnowledgeBackend("memory", InMemoryKnowledgeStore::new, new InMemoryPolicyIndex(),
        p -> new IngestStatus(p.corpus().passages().size(), p.corpus().passages().size()), () -> { });
  }

  @Override
  public void close() throws Exception {
    resources.close();
  }
}
