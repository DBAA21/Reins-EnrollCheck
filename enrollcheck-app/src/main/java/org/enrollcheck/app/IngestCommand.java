package org.enrollcheck.app;

import java.io.PrintStream;
import java.util.concurrent.Callable;
import org.enrollcheck.core.knowledge.Chunker;
import org.enrollcheck.core.knowledge.CorpusIngestor;
import org.enrollcheck.core.knowledge.MiniLmEmbedder;
import org.enrollcheck.core.knowledge.Neo4jConnection;
import org.enrollcheck.core.knowledge.Neo4jGraph;
import org.enrollcheck.core.plugin.PluginRegistry;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/**
 * {@code enrollcheck ingest <pluginId>}: writes a plugin's document types, requirements, rules and
 * embedded regulation chunks into Neo4j (KR-01, KR-02). The only command that writes regulation
 * nodes (KR-05). Connection from NEO4J_URI, NEO4J_USER and NEO4J_PASSWORD.
 *
 * <p>Exit codes: 0 ingested; 2 unknown plugin or no connection settings.
 */
@Command(name = "ingest", mixinStandardHelpOptions = true,
    description = "Ingest a plugin's regulation corpus and requirements into Neo4j.")
public final class IngestCommand implements Callable<Integer> {

  @Parameters(index = "0", paramLabel = "<pluginId>", description = "The plugin to ingest, e.g. daycare-ma.")
  String pluginId;

  PrintStream stdout = System.out;
  PrintStream stderr = System.err;
  java.util.Map<String, String> env = System.getenv();

  @Override
  public Integer call() {
    var plugin = PluginRegistry.fromClasspath().find(pluginId);
    if (plugin.isEmpty()) {
      stderr.println("Unknown plugin: " + pluginId);
      return 2;
    }
    org.neo4j.driver.Driver driver;
    try {
      driver = Neo4jConnection.fromEnv(env);
    } catch (IllegalStateException e) {
      stderr.println(e.getMessage());
      return 2;
    }
    try (driver) {
      long start = System.nanoTime();
      var report = new CorpusIngestor(new Neo4jGraph(driver), new MiniLmEmbedder(), new Chunker()).ingest(plugin.get());
      stdout.printf("Ingested %s: %d document types, %d requirements, %d rules, %d passages in %d chunks "
              + "(embeddings: %s) in %.1fs%n",
          report.pluginId(), report.documentTypes(), report.requirements(), report.rules(), report.passages(),
          report.chunks(), report.embeddingModel(), (System.nanoTime() - start) / 1e9);
      return 0;
    }
  }
}
