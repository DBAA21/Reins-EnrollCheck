package org.enrollcheck.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * DR-18: the organizations with their users for local runs and tests, loaded only in the local and test profiles (never
 * in prod). Two organizations, so isolation can be seen and tried (M4). Users get the password from {@code
 * ENROLLCHECK_SEED_PASSWORD}, so no password sits in the repo (AC-02); without it the seed is skipped. Each
 * organization is seeded once: one that exists by name, or one whose seed users already exist (it may have been renamed
 * on the Settings screen), is left alone (review finding 12, line S). An organization may name its time zone (DR-17);
 * otherwise it gets the platform default, as any new organization does.
 *
 * <p>In the local profile only, an organization may also get sample policy documents: every file in {@code
 * <samples-dir>/<policies>/<pluginId>/} (the repo's {@code samples/} folder), added through the normal upload path, so
 * they are checked, stored and indexed like any upload. The checklist comes from the folder name, so this
 * configuration names no domain. The test profile seeds none.
 */
@Component
@Profile({"local", "test"})
@EnableConfigurationProperties(SeedData.Settings.class)
public class SeedData {

  static final String PASSWORD = "ENROLLCHECK_SEED_PASSWORD";

  /** What to seed, from {@code enrollcheck.seed} in application-local.yml / the test configuration. */
  @ConfigurationProperties("enrollcheck.seed")
  public record Settings(String samplesDir, List<Org> organizations) {
    public record User(String name, String email, Role role) {}

    /**
     * {@code policies}: a folder under {@code samplesDir} with one sub-folder per checklist id; may be null. {@code
     * timeZone}: an IANA region id or UTC (DR-17); null for the platform default.
     */
    public record Org(String name, List<User> users, String policies, String timeZone) {
      @org.springframework.boot.context.properties.bind.ConstructorBinding
      public Org {
        users = users == null ? List.of() : List.copyOf(users);
        if (timeZone != null && !TimeZones.allowed(timeZone)) {
          throw new IllegalArgumentException("The seed organization " + name + " has a time zone EnrollCheck doesn't "
              + "accept: " + timeZone + ". Use an IANA region id such as America/New_York, or UTC.");
        }
      }

      public Org(String name, List<User> users, String policies) {
        this(name, users, policies, null);
      }
    }

    public Settings {
      samplesDir = samplesDir == null ? "samples" : samplesDir;
      organizations = organizations == null ? List.of() : List.copyOf(organizations);
    }
  }

  private static final Logger log = LoggerFactory.getLogger(SeedData.class);

  private final List<String> seededEmails = new ArrayList<>();

  public SeedData(Settings settings, OrganizationStore orgs, UserStore users, AccountService accounts,
      ReviewService reviews, Environment env, FirstPlatformAdmin platformAdminFirst, KnowledgeService knowledge,
      ResourceLoader files) {
    String password = env.getProperty(PASSWORD);
    if (password == null || password.isBlank()) {
      log.warn("Skipping the demo organizations: set {} to seed them", PASSWORD);
      return;
    }
    boolean local = env.matchesProfiles("local");
    String defaultZone = new TimeSettings(env.getProperty("enrollcheck.time.default-zone")).defaultZone();
    for (var o : settings.organizations()) {
      boolean exists = orgs.all().stream()
          .anyMatch(x -> x.name().toLowerCase(Locale.ROOT).equals(o.name().toLowerCase(Locale.ROOT)));
      // Renamed since it was seeded: its users are still there (emails are unique across organizations).
      boolean renamed = o.users().stream().anyMatch(u -> users.findByEmail(u.email()).isPresent());
      if (exists || renamed) {
        continue;
      }
      var org = orgs.create(o.name(), o.timeZone() == null ? defaultZone : o.timeZone());
      reviews.registry().ids().forEach(id -> orgs.setPluginEnabled(org.orgId(), id, true));
      int added = 0;
      for (var u : o.users()) {
        if (users.findByEmail(u.email()).isEmpty()) {
          accounts.create(org.orgId(), u.name(), u.email(), u.role(), password);
          seededEmails.add(u.email());
          added++;
        }
      }
      int policies = local ? seedPolicies(org.orgId(), settings.samplesDir(), o.policies(), knowledge, files) : 0;
      log.info("Seeded the demo organization {} with {} users and {} sample policies", o.name(), added, policies);
    }
  }

  /** Local only: each sample policy through the normal upload path. A missing or refused file is skipped. */
  private static int seedPolicies(OrgId orgId, String dir, String folder, KnowledgeService knowledge,
      ResourceLoader files) {
    if (folder == null || folder.isBlank()) {
      return 0;
    }
    int added = 0;
    try {
      var resolver = new org.springframework.core.io.support.PathMatchingResourcePatternResolver(files);
      for (var resource : resolver.getResources("file:" + dir + "/" + folder + "/*/*")) {
        String[] parts = resource.getURI().getPath().split("/");
        if (parts.length < 2 || resource.getFilename() == null || resource.getFilename().startsWith(".")) {
          continue;
        }
        String pluginId = parts[parts.length - 2];
        try {
          knowledge.upload(orgId, "seed", pluginId,
              List.of(new KnowledgeService.Upload(resource.getFilename(), resource.getContentAsByteArray())));
          added++;
        } catch (java.io.IOException | RuntimeException e) {
          log.warn("Skipping the sample policy {}: {}", resource.getFilename(), e.getMessage());
        }
      }
    } catch (java.io.IOException e) {
      log.warn("Skipping the sample policies in {}: {}", folder, e.getMessage());
    }
    return added;
  }

  List<String> seededEmails() {
    return List.copyOf(seededEmails);
  }
}
