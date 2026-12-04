package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** DR-01: PostgreSQL settings come only from environment variables, and missing ones are named. No database. */
class PgDatabaseSettingsTest {

  @Test
  void missingVariablesAreNamed() {
    assertThat(PgDatabase.Settings.missing(Map.of("POSTGRES_URL", "jdbc:postgresql://h/db")))
        .containsExactly("POSTGRES_USER", "POSTGRES_PASSWORD");
    assertThatThrownBy(() -> PgDatabase.Settings.fromEnv(Map.of()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD");
  }

  @Test
  void theMigrationUserDefaultsToTheAppUserOnlyWhenUnset() {
    var base = Map.of("POSTGRES_URL", "jdbc:postgresql://h/db", "POSTGRES_USER", "app", "POSTGRES_PASSWORD", "p");
    var s = PgDatabase.Settings.fromEnv(base);
    assertThat(s.migrationUser()).isEqualTo("app");
    var withOwner = new java.util.HashMap<>(base);
    withOwner.put("POSTGRES_MIGRATION_USER", "owner");
    withOwner.put("POSTGRES_MIGRATION_PASSWORD", "op");
    var s2 = PgDatabase.Settings.fromEnv(withOwner);
    assertThat(s2.migrationUser()).isEqualTo("owner");
    assertThat(s2.migrationPassword()).isEqualTo("op");
    assertThat(s2.appUser()).isEqualTo("app");
  }

  @Test
  void roleNamesAreQuotedIdentifiers() {
    assertThat(PgDatabase.quoteIdent("enrollcheck_app")).isEqualTo("\"enrollcheck_app\"");
    assertThat(PgDatabase.quoteIdent("x\"; drop table users; --")).isEqualTo("\"x\"\"; drop table users; --\"");
    assertThatThrownBy(() -> PgDatabase.quoteIdent(" ")).isInstanceOf(IllegalArgumentException.class);
  }
}
