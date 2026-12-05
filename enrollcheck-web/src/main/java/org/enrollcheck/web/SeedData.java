package org.enrollcheck.web;

import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * DR-18: one organization with its users for local runs and tests, loaded only in the local and test profiles (never
 * in prod). Users get the password from {@code ENROLLCHECK_SEED_PASSWORD}, so no password sits in the repo (AC-02);
 * without it the seed is skipped. Runs once: when any organization exists, it does nothing.
 */
@Component
@Profile({"local", "test"})
@EnableConfigurationProperties(SeedData.Settings.class)
public class SeedData {

  static final String PASSWORD = "ENROLLCHECK_SEED_PASSWORD";

  /** What to seed, from {@code enrollcheck.seed} in application-local.yml / the test configuration. */
  @ConfigurationProperties("enrollcheck.seed")
  public record Settings(String organization, List<User> users) {
    public record User(String name, String email, Role role) {}

    public Settings {
      organization = organization == null ? "Demo organization" : organization;
      users = users == null ? List.of() : List.copyOf(users);
    }
  }

  private static final Logger log = LoggerFactory.getLogger(SeedData.class);

  private final List<String> seededEmails = new ArrayList<>();

  public SeedData(Settings settings, OrganizationStore orgs, UserStore users, AccountService accounts,
      ReviewService reviews, Environment env, FirstPlatformAdmin platformAdminFirst) {
    if (!orgs.all().isEmpty()) {
      return;
    }
    String password = env.getProperty(PASSWORD);
    if (password == null || password.isBlank()) {
      log.warn("Skipping the demo organization: set {} to seed it", PASSWORD);
      return;
    }
    var org = orgs.create(settings.organization());
    reviews.registry().ids().forEach(id -> orgs.setPluginEnabled(org.orgId(), id, true));
    for (var u : settings.users()) {
      if (users.findByEmail(u.email()).isEmpty()) {
        accounts.create(org.orgId(), u.name(), u.email(), u.role(), password);
        seededEmails.add(u.email());
      }
    }
    log.info("Seeded the demo organization with {} users", seededEmails.size());
  }

  List<String> seededEmails() {
    return List.copyOf(seededEmails);
  }
}
