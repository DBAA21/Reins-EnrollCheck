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
        "--ENROLLCHECK_DATA_DIR=" + data, "--ENROLLCHECK_LLM_MODEL=m", "--enrollcheck.web.store=postgres"))
        .satisfies(e -> assertThat(root(e).getMessage())
            .isEqualTo("The prod profile can't start: set ANTHROPIC_API_KEY."));
  }

  @Test
  void prodStartsWithNoDemoData() {
    try (var ctx = start("prod", "--POSTGRES_URL=jdbc:postgresql://db/x", "--POSTGRES_USER=app",
        "--POSTGRES_PASSWORD=p", "--POSTGRES_MIGRATION_USER=owner", "--POSTGRES_MIGRATION_PASSWORD=o",
        "--ENROLLCHECK_DATA_DIR=" + data, "--ENROLLCHECK_LLM_MODEL=m", "--ANTHROPIC_API_KEY=not-a-real-key",
        "--ENROLLCHECK_ADMIN_EMAIL=root@example.org", "--ENROLLCHECK_ADMIN_PASSWORD=root-password-123",
        "--ENROLLCHECK_SEED_PASSWORD=seed-password-123",
        // The model client isn't under test here, and its key is read from the process environment.
        "--enrollcheck.web.llm=fake")) {
      assertThat(ctx.getBean(OrganizationStore.class).all()).as("no demo organization in prod").isEmpty();
      assertThat(ctx.getBeansOfType(SeedData.class)).isEmpty();
      assertThat(ctx.getBean(UserStore.class).anyPlatformAdmin()).isTrue();
    }
  }

  @Test
  void theTestProfileSeedsOneOrganization() {
    try (var ctx = start("test")) {
      var orgs = ctx.getBean(OrganizationStore.class).all();
      assertThat(orgs).singleElement().satisfies(o -> assertThat(o.name()).isEqualTo("Test organization"));
      assertThat(ctx.getBean(UserStore.class).list(orgs.get(0).orgId())).hasSize(2);
      assertThat(ctx.getBean(OrganizationStore.class).enabledPlugins(orgs.get(0).orgId()))
          .contains("library-card", "daycare-ma", "onboarding-ma");
    }
  }

  @Test
  void withoutASeedPasswordTheSeedIsSkipped() {
    try (var ctx = start("test", "--ENROLLCHECK_SEED_PASSWORD=")) {
      assertThat(ctx.getBean(OrganizationStore.class).all()).isEmpty();
    }
  }
}
