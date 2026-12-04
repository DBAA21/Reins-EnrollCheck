package org.enrollcheck.web;

import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * DR-01: the prod profile refuses to start when any setting it needs is missing, and names every missing variable.
 * Checked before the database pool opens (StoreConfig). Local and test profiles fall back to their own defaults.
 */
@Component
@Profile("prod")
public class RequiredSettings {

  /** What prod needs from the environment. The first platform admin's variables are checked by FirstPlatformAdmin. */
  static final List<String> REQUIRED = List.of(
      "POSTGRES_URL", "POSTGRES_USER", "POSTGRES_PASSWORD", "POSTGRES_MIGRATION_USER", "POSTGRES_MIGRATION_PASSWORD",
      "ENROLLCHECK_DATA_DIR", "ENROLLCHECK_LLM_MODEL", "ANTHROPIC_API_KEY");

  private final Environment env;

  public RequiredSettings(Environment env) {
    this.env = env;
    check();
  }

  /** @throws IllegalStateException naming every missing variable */
  public void check() {
    List<String> missing = new ArrayList<>();
    for (String k : REQUIRED) {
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
