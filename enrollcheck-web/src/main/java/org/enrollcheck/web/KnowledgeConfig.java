package org.enrollcheck.web;

import org.enrollcheck.core.knowledge.IngestStatus;
import org.enrollcheck.core.knowledge.MiniLmEmbedder;
import org.enrollcheck.core.knowledge.Neo4jConnection;
import org.enrollcheck.core.knowledge.Neo4jGraph;
import org.enrollcheck.core.knowledge.Neo4jKnowledgeStore;
import org.enrollcheck.core.knowledge.Neo4jPolicyIndex;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Picks the knowledge backend (review finding 13): {@code enrollcheck.web.knowledge=memory} (default; the test
 * profile), {@code neo4j} (NEO4J_* from the environment), or {@code auto} (the local and prod profiles: neo4j when
 * NEO4J_URI is set, as the readiness check does, otherwise memory). With
 * Neo4j the app creates only the policy chunks' constraint; the shared regulations come from the ingest command, and
 * a review of a plugin whose regulations aren't ingested fails plainly before it starts (ReviewService).
 */
@Configuration
public class KnowledgeConfig {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(KnowledgeConfig.class);

  @Bean(destroyMethod = "close")
  KnowledgeBackend knowledgeBackend(@Value("${enrollcheck.web.knowledge:memory}") String choice, Environment env,
      org.enrollcheck.core.store.OrganizationStore orgs) {
    KnowledgeBackend backend = backend(choice, env);
    // DR-16: a review's graph load is refused for an organization that is being deleted (checked before the write).
    return new KnowledgeBackend(backend.name(), p -> new org.enrollcheck.core.knowledge.ActiveOrganizationKnowledge(
        backend.stores().apply(p), orgs::active), backend.policies(), backend.ingest(), backend.resources(),
        backend.graph());
  }

  private static KnowledgeBackend backend(String choice, Environment env) {
    if (choice.equals("auto")) {
      String uri = env.getProperty("NEO4J_URI");
      choice = uri == null || uri.isBlank() ? "memory" : "neo4j";
      if (choice.equals("memory") && env.matchesProfiles("prod")) {
        log.warn("NEO4J_URI is not set: reviews search in memory, and organization policies are kept in memory only");
      }
    }
    return switch (choice) {
      case "memory" -> KnowledgeBackend.memory();
      case "neo4j" -> neo4j(env);
      default -> throw new IllegalStateException("enrollcheck.web.knowledge must be memory or neo4j, not " + choice);
    };
  }

  private static KnowledgeBackend neo4j(Environment env) {
    var driver = Neo4jConnection.fromEnv(new StoreConfig.EnvironmentMap(env));
    var graph = new Neo4jGraph(driver);
    var embedder = new MiniLmEmbedder();
    var policies = new Neo4jPolicyIndex(graph, embedder);
    policies.ensureSchema();
    return new KnowledgeBackend("neo4j", p -> new Neo4jKnowledgeStore(graph, embedder, p), policies,
        p -> IngestStatus.of(graph, p.id()), driver::close,
        new org.enrollcheck.core.knowledge.Neo4jOrgGraph(graph));
  }
}
