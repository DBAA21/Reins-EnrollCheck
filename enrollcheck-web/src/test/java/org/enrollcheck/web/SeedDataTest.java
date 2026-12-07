package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyStore;
import org.enrollcheck.core.store.UserStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * DR-18, review finding 12: every configured organization is seeded once, by name; sample policies come only in the
 * local profile, through the normal upload path, and get indexed like any upload.
 */
class SeedDataTest {

  @TempDir Path data;
  @TempDir Path samples;

  private ConfigurableApplicationContext start(String profile, String... args) {
    var all = new java.util.ArrayList<String>(java.util.List.of("--server.port=0", "--enrollcheck.web.data-dir=" + data,
        "--spring.profiles.active=" + profile, "--enrollcheck.web.store=memory", "--enrollcheck.web.knowledge=memory",
        "--ENROLLCHECK_ADMIN_EMAIL=root@example.org", "--ENROLLCHECK_ADMIN_PASSWORD=root-password-123",
        "--ENROLLCHECK_SEED_PASSWORD=seed-password-123"));
    all.addAll(java.util.List.of(args));
    return new SpringApplicationBuilder(EnrollCheckWebApp.class).run(all.toArray(String[]::new));
  }

  @Test
  void theLocalProfileSeedsTwoOrganizationsWithTheirSamplePolicies() throws Exception {
    Files.createDirectories(samples.resolve("org-knowledge/demo-organization/daycare-ma"));
    Files.createDirectories(samples.resolve("org-knowledge/second-demo-organization/daycare-ma"));
    Files.writeString(samples.resolve("org-knowledge/demo-organization/daycare-ma/enrollment-file-policy.md"),
        "# One\n## Rule\nCards are stamped.");
    Files.writeString(samples.resolve("org-knowledge/second-demo-organization/daycare-ma/enrollment-file-policy.md"),
        "# Two\n## Rule\nCards are signed.");
    try (var ctx = start("local", "--ENROLLCHECK_SAMPLES_DIR=" + samples, "--NEO4J_URI=")) {
      var orgs = ctx.getBean(OrganizationStore.class).all();
      assertThat(orgs).extracting(o -> o.name()).containsExactlyInAnyOrder("Demo organization",
          "Second demo organization");
      var policies = ctx.getBean(PolicyStore.class);
      for (var o : orgs) {
        assertThat(ctx.getBean(UserStore.class).list(o.orgId())).hasSize(2);
        Instant until = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(until)
            && !policies.list(o.orgId()).stream().allMatch(d -> d.status() == PolicyDocument.Status.READY)) {
          Thread.sleep(50);
        }
        assertThat(policies.list(o.orgId())).singleElement().satisfies(d -> {
          assertThat(d.status()).isEqualTo(PolicyDocument.Status.READY);
          assertThat(d.pluginId()).isEqualTo("daycare-ma");
          assertThat(d.uploadedBy()).isEqualTo("seed");
        });
      }
    }
  }

  @Test
  void anOrganizationThatExistsIsLeftAloneAndTheOthersAreStillSeeded() {
    try (var ctx = start("test")) {
      var orgs = ctx.getBean(OrganizationStore.class);
      var users = ctx.getBean(UserStore.class);
      assertThat(orgs.all()).hasSize(2);
      // Run the seed again, as a restart on the same database would: nothing is added twice.
      new SeedData(ctx.getBean(SeedData.Settings.class), orgs, users, ctx.getBean(AccountService.class),
          ctx.getBean(ReviewService.class), ctx.getEnvironment(), ctx.getBean(FirstPlatformAdmin.class),
          ctx.getBean(KnowledgeService.class), ctx);
      assertThat(orgs.all()).hasSize(2);
      // One organization removed from what exists: only it is seeded again.
      var settings = new SeedData.Settings(null, java.util.List.of(
          new SeedData.Settings.Org("Test organization", java.util.List.of(), null),
          new SeedData.Settings.Org("Third test organization", java.util.List.of(
              new SeedData.Settings.User("tia", "tia@third-test.example", org.enrollcheck.core.store.Role.STAFF)),
              null)));
      var again = new SeedData(settings, orgs, users, ctx.getBean(AccountService.class),
          ctx.getBean(ReviewService.class), ctx.getEnvironment(), ctx.getBean(FirstPlatformAdmin.class),
          ctx.getBean(KnowledgeService.class), ctx);
      assertThat(orgs.all()).extracting(o -> o.name()).containsExactlyInAnyOrder("Test organization",
          "Second test organization", "Third test organization");
      assertThat(again.seededEmails()).containsExactly("tia@third-test.example");
    }
  }

  @Test
  void theTestProfileSeedsNoPolicies() {
    try (var ctx = start("test")) {
      var policies = ctx.getBean(PolicyStore.class);
      for (var o : ctx.getBean(OrganizationStore.class).all()) {
        assertThat(policies.list(o.orgId())).isEmpty();
      }
    }
  }
}
