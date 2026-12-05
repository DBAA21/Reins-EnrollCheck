package org.enrollcheck.store;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;

/**
 * The PostgreSQL database (D17): Flyway migrations at start (DS-01), then a connection pool for the app. Settings come
 * only from environment variables. Migrations run as the schema owner ({@code POSTGRES_MIGRATION_USER}); the app
 * connects as its own role ({@code POSTGRES_USER}), which gets only the grants the migrations give it, so for example
 * it can't change audit events (DS-02). Without a migration user the app role migrates too (local runs only).
 */
public final class PgDatabase implements AutoCloseable {

  /**
   * Connection settings.
   *
   * @param url a JDBC URL, {@code jdbc:postgresql://host:5432/db}
   */
  public record Settings(String url, String appUser, String appPassword, String migrationUser,
      String migrationPassword, Duration connectionTimeout, int maxPoolSize) {

    public static final List<String> REQUIRED = List.of("POSTGRES_URL", "POSTGRES_USER", "POSTGRES_PASSWORD");

    /** The required variables that are missing or blank (DR-01). */
    public static List<String> missing(Map<String, String> env) {
      List<String> out = new ArrayList<>();
      for (String k : REQUIRED) {
        if (env.get(k) == null || env.get(k).isBlank()) {
          out.add(k);
        }
      }
      return out;
    }

    public static Settings fromEnv(Map<String, String> env) {
      List<String> missing = missing(env);
      if (!missing.isEmpty()) {
        throw new IllegalStateException("PostgreSQL is not configured. Set " + String.join(", ", missing) + ".");
      }
      String migUser = env.getOrDefault("POSTGRES_MIGRATION_USER", "");
      return new Settings(env.get("POSTGRES_URL"), env.get("POSTGRES_USER"), env.get("POSTGRES_PASSWORD"),
          migUser.isBlank() ? env.get("POSTGRES_USER") : migUser,
          migUser.isBlank() ? env.get("POSTGRES_PASSWORD") : env.getOrDefault("POSTGRES_MIGRATION_PASSWORD", ""),
          Duration.ofSeconds(Long.parseLong(env.getOrDefault("POSTGRES_CONNECTION_TIMEOUT_SECONDS", "5"))),
          Integer.parseInt(env.getOrDefault("POSTGRES_MAX_POOL_SIZE", "10")));
    }
  }

  private final HikariDataSource pool;

  private PgDatabase(HikariDataSource pool) {
    this.pool = pool;
  }

  /** Migrates the schema to the current version, then opens the app's pool. */
  public static PgDatabase start(Settings s) {
    migrate(s);
    HikariConfig c = new HikariConfig();
    c.setJdbcUrl(s.url());
    c.setUsername(s.appUser());
    c.setPassword(s.appPassword());
    c.setConnectionTimeout(s.connectionTimeout().toMillis());
    c.setMaximumPoolSize(s.maxPoolSize());
    c.setPoolName("enrollcheck");
    // DR-02: every session works in UTC, whatever the server's default.
    c.setConnectionInitSql("SET TIME ZONE 'UTC'");
    return new PgDatabase(new HikariDataSource(c));
  }

  /** DS-01: a fresh database reaches the current schema. */
  public static void migrate(Settings s) {
    Flyway.configure()
        .dataSource(s.url(), s.migrationUser(), s.migrationPassword())
        .locations("classpath:db/migration")
        .placeholders(Map.of("appRole", quoteIdent(s.appUser())))
        .load()
        .migrate();
  }

  public DataSource dataSource() {
    return pool;
  }

  @Override
  public void close() {
    pool.close();
  }

  /** A role name as a quoted SQL identifier, so a placeholder can't inject SQL. */
  static String quoteIdent(String name) {
    if (name == null || name.isBlank() || name.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("not a valid role name");
    }
    return '"' + name.replace("\"", "\"\"") + '"';
  }
}
