package org.enrollcheck.web;

import java.sql.Connection;
import java.time.Duration;
import javax.sql.DataSource;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Config;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * DR-04: what readiness depends on. PostgreSQL whenever the app runs on it, and Neo4j when {@code NEO4J_URI} is set.
 * Each check gives up after a few seconds, so a dead database makes readiness fail instead of hang. Details are
 * never shown to callers (the endpoint answers only UP or DOWN).
 */
@Component("dependencies")
public class DependencyHealth extends AbstractHealthIndicator implements DisposableBean {

  static final Duration TIMEOUT = Duration.ofSeconds(3);

  private final DataSource dataSource;
  private final Driver neo4j;

  @org.springframework.beans.factory.annotation.Autowired
  public DependencyHealth(ObjectProvider<DataSource> dataSource, Environment env) {
    super("A dependency of EnrollCheck is not reachable");
    this.dataSource = dataSource.getIfAvailable();
    String uri = env.getProperty("NEO4J_URI");
    String password = env.getProperty("NEO4J_PASSWORD");
    this.neo4j = uri == null || uri.isBlank() || password == null || password.isBlank() ? null
        : GraphDatabase.driver(uri, AuthTokens.basic(env.getProperty("NEO4J_USER", "neo4j"), password),
            Config.builder().withConnectionTimeout(TIMEOUT.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)
                .withConnectionAcquisitionTimeout(TIMEOUT.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS).build());
  }

  /** For tests. */
  DependencyHealth(DataSource dataSource, Driver neo4j) {
    super("A dependency of EnrollCheck is not reachable");
    this.dataSource = dataSource;
    this.neo4j = neo4j;
  }

  @Override
  protected void doHealthCheck(Health.Builder builder) throws Exception {
    if (dataSource != null) {
      try (Connection c = dataSource.getConnection()) {
        if (!c.isValid((int) TIMEOUT.toSeconds())) {
          builder.down().withDetail("postgres", "not valid");
          return;
        }
      }
      builder.withDetail("postgres", "up");
    }
    if (neo4j != null) {
      neo4j.verifyConnectivity();
      builder.withDetail("neo4j", "up");
    }
    builder.up();
  }

  @Override
  public void destroy() {
    if (neo4j != null) {
      neo4j.close();
    }
  }
}
