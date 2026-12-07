package org.enrollcheck.web;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * DR-01: the prod profile refuses to start when any setting it needs is missing, and names every missing variable.
 * It runs as a bean factory post-processor, before any application bean (the database pool, the review system) is
 * created. Local and test profiles fall back to their own defaults.
 */
@Component
@Profile("prod")
public class RequiredSettings implements BeanFactoryPostProcessor, EnvironmentAware {

  /** What prod needs from the environment. The first platform admin's variables are checked by FirstPlatformAdmin. */
  static final List<String> REQUIRED = List.of(
      "POSTGRES_URL", "POSTGRES_USER", "POSTGRES_PASSWORD", "POSTGRES_MIGRATION_USER", "POSTGRES_MIGRATION_PASSWORD",
      "ENROLLCHECK_DATA_DIR", "ENROLLCHECK_LLM_MODEL", "ANTHROPIC_API_KEY", "ENROLLCHECK_ENCRYPTION_KEY",
      // DR-14: the key of the sign-in attempts' pseudonyms (outside prod a fixed dev/test key is used).
      "ENROLLCHECK_SIGN_IN_KEY");

  /** Also required when organization knowledge lives in Neo4j ({@code enrollcheck.web.knowledge=neo4j}, prod's). */
  static final List<String> NEO4J = List.of("NEO4J_URI", "NEO4J_USER", "NEO4J_PASSWORD");

  private Environment env;

  @Override
  public void setEnvironment(Environment environment) {
    this.env = environment;
  }

  @Override
  public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
    check(env);
  }

  /** @throws IllegalStateException for in-memory stores, or naming every missing variable */
  static void check(Environment env) {
    if (!"postgres".equals(env.getProperty("enrollcheck.web.store"))) {
      throw new IllegalStateException("The prod profile can't start with in-memory stores: "
          + "enrollcheck.web.store must be postgres.");
    }
    List<String> missing = new ArrayList<>();
    List<String> required = new ArrayList<>(REQUIRED);
    if ("neo4j".equals(env.getProperty("enrollcheck.web.knowledge"))) {
      required.addAll(NEO4J);
    }
    for (String k : required) {
      String v = env.getProperty(k);
      if (v == null || v.isBlank()) {
        missing.add(k);
      }
    }
    if (!missing.isEmpty()) {
      throw new IllegalStateException("The prod profile can't start: set " + String.join(", ", missing) + ".");
    }
  }
}
