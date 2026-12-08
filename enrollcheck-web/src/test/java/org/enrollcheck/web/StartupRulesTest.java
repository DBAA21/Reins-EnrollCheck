package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.UserStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * AC-02, DR-01, DR-18: what the app refuses or does at start, per profile. Each case starts a real application
 * context with in-memory stores (no database), so command-line arguments stand in for environment variables.
 */
class StartupRulesTest {

  @TempDir Path data;

  /**
   * Exactly {@code profile} (the test classpath would otherwise add "test"), with in-memory stores unless an argument
   * names the store.
   */
  private ConfigurableApplicationContext start(String profile, String... args) {
    var all = new java.util.ArrayList<String>(java.util.List.of("--server.port=0", "--enrollcheck.web.data-dir=" + data,
        "--spring.profiles.active=" + profile));
    if (java.util.Arrays.stream(args).noneMatch(a -> a.startsWith("--enrollcheck.web.store="))) {
      all.add("--enrollcheck.web.store=memory");
    }
    all.addAll(java.util.List.of(args));
    return new SpringApplicationBuilder(EnrollCheckWebApp.class).run(all.toArray(String[]::new));
  }

  private static Throwable root(Throwable t) {
    while (t.getCause() != null) {
      t = t.getCause();
    }
    return t;
  }

  @Test
  void refusesToStartWithoutTheFirstPlatformAdminsVariables() {
    assertThatThrownBy(() -> start("test", "--ENROLLCHECK_ADMIN_EMAIL=", "--ENROLLCHECK_ADMIN_PASSWORD="))
        .satisfies(e -> assertThat(root(e).getMessage())
            .contains("No platform admin exists yet")
            .contains("ENROLLCHECK_ADMIN_EMAIL").contains("ENROLLCHECK_ADMIN_PASSWORD"));
  }

  @Test
  void refusesAWeakFirstPassword() {
    assertThatThrownBy(() -> start("test", "--ENROLLCHECK_ADMIN_PASSWORD=short"))
        .satisfies(e -> assertThat(root(e).getMessage()).contains("at least 12 characters"));
  }

  @Test
  void prodRefusesToStartWithAMissingVariable() {
    // Everything prod needs except ANTHROPIC_API_KEY.
    assertThatThrownBy(() -> start("prod", "--POSTGRES_URL=jdbc:postgresql://db/x", "--POSTGRES_USER=app",
        "--POSTGRES_PASSWORD=p", "--POSTGRES_MIGRATION_USER=owner", "--POSTGRES_MIGRATION_PASSWORD=o",
        "--ENROLLCHECK_DATA_DIR=" + data, "--ENROLLCHECK_LLM_MODEL=m", "--enrollcheck.web.store=postgres",
        "--ENROLLCHECK_ENCRYPTION_KEY=" + SystemServicesConfigTest.freshKey(),
        // Blank on purpose: a developer's shell may export the real key.
        "--ANTHROPIC_API_KEY="))
        .satisfies(e -> assertThat(root(e).getMessage())
            .isEqualTo("The prod profile can't start: set ANTHROPIC_API_KEY, ENROLLCHECK_SIGN_IN_KEY, NEO4J_URI, NEO4J_USER, "
                + "NEO4J_PASSWORD."));
  }

  @Test
  void prodRefusesInMemoryStores() {
    assertThatThrownBy(() -> start("prod", "--enrollcheck.web.store=memory"))
        .satisfies(e -> assertThat(root(e).getMessage()).contains("can't start with in-memory stores"));
  }

  /** DR-18: the seed is bound to the local and test profiles. Prod on PostgreSQL is in SessionPersistenceIT. */
  @Test
  void theSeedLoadsOnlyInTheLocalAndTestProfiles() {
    var profile = SeedData.class.getAnnotation(org.springframework.context.annotation.Profile.class);
    assertThat(profile.value()).containsExactlyInAnyOrder("local", "test");
  }

  @Test
  void theTestProfileSeedsTwoOrganizations() {
    try (var ctx = start("test")) {
      var orgs = ctx.getBean(OrganizationStore.class).all();
      assertThat(orgs).extracting(o -> o.name()).containsExactlyInAnyOrder("Test organization",
          "Second test organization");
      for (var o : orgs) {
        assertThat(ctx.getBean(UserStore.class).list(o.orgId())).hasSize(2);
        assertThat(ctx.getBean(OrganizationStore.class).enabledPlugins(o.orgId()))
            .contains("library-card", "daycare-ma", "onboarding-ma");
      }
    }
  }

  /** DR-17: an invalid platform default zone stops the app in every profile, naming the variable. */
  @Test
  void anInvalidDefaultTimeZoneRefusesToStart() {
    for (String zone : java.util.List.of("Mars/Olympus", "+05:00", "US/Eastern")) {
      assertThatThrownBy(() -> start("test", "--ENROLLCHECK_DEFAULT_TIME_ZONE=" + zone))
          .satisfies(e -> assertThat(root(e).getMessage()).contains("ENROLLCHECK_DEFAULT_TIME_ZONE").contains(zone));
    }
  }

  /** DR-17: a valid platform default is written into each seeded organization at creation. */
  @Test
  void theDefaultTimeZoneIsWrittenIntoNewOrganizations() {
    try (var ctx = start("test", "--ENROLLCHECK_DEFAULT_TIME_ZONE=America/Chicago")) {
      var orgs = ctx.getBean(OrganizationStore.class);
      assertThat(orgs.all()).isNotEmpty().allSatisfy(o ->
          assertThat(orgs.settings(o.orgId()).orElseThrow().timeZone()).isEqualTo("America/Chicago"));
    }
  }

  @Test
  void withoutASeedPasswordTheSeedIsSkipped() {
    try (var ctx = start("test", "--ENROLLCHECK_SEED_PASSWORD=")) {
      assertThat(ctx.getBean(OrganizationStore.class).all()).isEmpty();
    }
  }
}
