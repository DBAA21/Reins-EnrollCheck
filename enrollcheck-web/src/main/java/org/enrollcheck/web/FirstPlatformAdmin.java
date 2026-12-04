package org.enrollcheck.web;

import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * AC-02: the first platform admin is created at first start from {@code ENROLLCHECK_ADMIN_EMAIL} and {@code
 * ENROLLCHECK_ADMIN_PASSWORD} (and optionally {@code ENROLLCHECK_ADMIN_NAME}). No default password exists anywhere in
 * the repo: without a platform admin and without those variables, the app refuses to start.
 */
@Component
public class FirstPlatformAdmin {

  static final String EMAIL = "ENROLLCHECK_ADMIN_EMAIL";
  static final String PASSWORD = "ENROLLCHECK_ADMIN_PASSWORD";
  static final String NAME = "ENROLLCHECK_ADMIN_NAME";

  private static final Logger log = LoggerFactory.getLogger(FirstPlatformAdmin.class);

  public FirstPlatformAdmin(UserStore users, AccountService accounts, Environment env) {
    if (users.anyPlatformAdmin()) {
      return;
    }
    String email = env.getProperty(EMAIL);
    String password = env.getProperty(PASSWORD);
    if (email == null || email.isBlank() || password == null || password.isBlank()) {
      throw new IllegalStateException("No platform admin exists yet. Set " + EMAIL + " and " + PASSWORD
          + " to create the first one at start.");
    }
    var problems = AccountService.problems(env.getProperty(NAME, "Platform admin"), email, password);
    if (!problems.isEmpty()) {
      throw new IllegalStateException("The first platform admin can't be created: " + String.join(" ", problems));
    }
    accounts.create(null, env.getProperty(NAME, "Platform admin"), email, Role.PLATFORM_ADMIN, password);
    // The email identifies the account; the password is never logged (DR-07).
    log.info("Created the first platform admin");
  }
}
