package org.enrollcheck.core.knowledge;

import java.util.Map;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;

/**
 * Opens a Neo4j driver from environment variables only (SPEC section 10): NEO4J_URI (default
 * bolt://localhost:7687), NEO4J_USER (default neo4j) and NEO4J_PASSWORD (required). The password is
 * never logged or echoed.
 */
public final class Neo4jConnection {

  private Neo4jConnection() {}

  public static Driver fromEnv() {
    return fromEnv(System.getenv());
  }

  public static Driver fromEnv(Map<String, String> env) {
    String uri = env.getOrDefault("NEO4J_URI", "bolt://localhost:7687");
    String user = env.getOrDefault("NEO4J_USER", "neo4j");
    String password = env.get("NEO4J_PASSWORD");
    if (password == null || password.isBlank()) {
      throw new IllegalStateException("NEO4J_PASSWORD is not set. Load it into the environment (see CLAUDE.md, .env).");
    }
    Driver driver = GraphDatabase.driver(uri, AuthTokens.basic(user, password));
    driver.verifyConnectivity();
    return driver;
  }
}
