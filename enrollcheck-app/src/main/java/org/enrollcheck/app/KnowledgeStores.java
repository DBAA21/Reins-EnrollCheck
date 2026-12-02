package org.enrollcheck.app;

import java.util.Map;
import java.util.function.Function;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.knowledge.MiniLmEmbedder;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.core.knowledge.Neo4jConnection;
import org.enrollcheck.core.knowledge.Neo4jGraph;
import org.enrollcheck.core.knowledge.Neo4jKnowledgeStore;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.neo4j.driver.Driver;

/** The knowledge store a command uses ({@code --store memory|neo4j}), and the driver to close after. */
final class KnowledgeStores implements AutoCloseable {

  enum Choice { memory, neo4j }

  /** The store can't be used; the message says why and what to do. */
  static final class Unavailable extends Exception {
    Unavailable(String message) {
      super(message);
    }
  }

  final Function<EnrollCheckPlugin, KnowledgeStore> factory;
  private final Driver driver;

  private KnowledgeStores(Function<EnrollCheckPlugin, KnowledgeStore> factory, Driver driver) {
    this.factory = factory;
    this.driver = driver;
  }

  /** For neo4j, connects from {@code env} and checks that {@code pluginId}'s corpus was ingested. */
  static KnowledgeStores open(Choice choice, Map<String, String> env, String pluginId) throws Unavailable {
    if (choice == Choice.memory) {
      return new KnowledgeStores(InMemoryKnowledgeStore::new, null);
    }
    Driver driver;
    try {
      driver = Neo4jConnection.fromEnv(env);
    } catch (RuntimeException e) {
      throw new Unavailable("Cannot connect to Neo4j: " + e.getMessage());
    }
    var graph = new Neo4jGraph(driver);
    java.util.List<org.enrollcheck.core.knowledge.GraphRow> rows;
    try {
      rows = graph.read(NamedQuery.COUNT_REGULATION_CHUNKS, Map.of("pluginId", pluginId));
    } catch (RuntimeException e) {
      driver.close();
      throw new Unavailable("Cannot read from Neo4j: " + e.getMessage());
    }
    if (rows.isEmpty() || ((Number) rows.get(0).values().get("chunks")).longValue() == 0) {
      driver.close();
      throw new Unavailable("No regulation chunks for " + pluginId + " in Neo4j. Run `enrollcheck ingest "
          + pluginId + "` first.");
    }
    var embedder = new MiniLmEmbedder();
    return new KnowledgeStores(p -> new Neo4jKnowledgeStore(graph, embedder, p), driver);
  }

  @Override
  public void close() {
    if (driver != null) {
      driver.close();
    }
  }
}
