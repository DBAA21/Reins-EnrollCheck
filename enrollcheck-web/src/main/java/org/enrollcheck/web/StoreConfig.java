package org.enrollcheck.web;

import java.time.Clock;
import javax.sql.DataSource;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.UserStore;
import org.enrollcheck.store.PgDatabase;
import org.enrollcheck.store.PgOrganizationStore;
import org.enrollcheck.store.PgUserStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Which stores the app uses (DS-03): {@code enrollcheck.web.store=postgres} (the local and prod profiles) or {@code
 * memory} (the test profile, so unit tests need no database). Only this class names a store implementation; the rest
 * of the web app sees the core interfaces (TI-01).
 */
@Configuration
public class StoreConfig {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Configuration
  @ConditionalOnProperty(name = "enrollcheck.web.store", havingValue = "postgres")
  static class Postgres {

    /** Settings only from environment variables (DR-01); the prod profile checks them all first. */
    @Bean(destroyMethod = "close")
    PgDatabase database(Environment env, ObjectProvider<RequiredSettings> required) {
      required.ifAvailable(RequiredSettings::check);
      return PgDatabase.start(PgDatabase.Settings.fromEnv(new EnvironmentMap(env)));
    }

    /** Also the DataSource that Spring Session JDBC finds (DR-03). */
    @Bean
    DataSource dataSource(PgDatabase db) {
      return db.dataSource();
    }

    @Bean
    OrganizationStore organizationStore(PgDatabase db, Clock clock) {
      return new PgOrganizationStore(db.dataSource(), clock);
    }

    @Bean
    UserStore userStore(PgDatabase db) {
      return new PgUserStore(db.dataSource());
    }
  }

  @Configuration
  @ConditionalOnProperty(name = "enrollcheck.web.store", havingValue = "memory", matchIfMissing = true)
  static class Memory {

    @Bean
    OrganizationStore organizationStore(Clock clock) {
      return new InMemoryOrganizationStore(clock);
    }

    @Bean
    UserStore userStore() {
      return new InMemoryUserStore();
    }
  }

  /** Spring's environment (system environment, then properties) as the map PgDatabase reads. */
  static final class EnvironmentMap extends java.util.AbstractMap<String, String> {
    private final Environment env;

    EnvironmentMap(Environment env) {
      this.env = env;
    }

    @Override
    public String get(Object key) {
      return env.getProperty(String.valueOf(key));
    }

    @Override
    public String getOrDefault(Object key, String fallback) {
      String v = get(key);
      return v == null ? fallback : v;
    }

    @Override
    public java.util.Set<Entry<String, String>> entrySet() {
      throw new UnsupportedOperationException("look up single keys only");
    }
  }
}
