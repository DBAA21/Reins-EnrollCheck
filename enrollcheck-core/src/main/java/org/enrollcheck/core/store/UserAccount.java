package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * A person who signs in (requirements section 2). A platform admin belongs to no organization ({@code orgId} null);
 * everyone else belongs to exactly one. The password is kept only as a salted hash (AC-01).
 */
public record UserAccount(UUID userId, OrgId orgId, String name, String email, Role role, String passwordHash,
    boolean active, Instant createdAt, Instant lastSignInAt) {

  public UserAccount {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(email, "email");
    email = normalizeEmail(email);
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(passwordHash, "passwordHash");
    Objects.requireNonNull(createdAt, "createdAt");
    if ((role == Role.PLATFORM_ADMIN) != (orgId == null)) {
      throw new IllegalArgumentException("a platform admin has no organization; everyone else has one");
    }
  }

  /** Emails compare without case and surrounding spaces. */
  public static String normalizeEmail(String email) {
    return email.strip().toLowerCase(Locale.ROOT);
  }

  public UserAccount withChanges(String newName, Role newRole, Boolean newActive) {
    return new UserAccount(userId, orgId, newName == null ? name : newName, email, newRole == null ? role : newRole,
        passwordHash, newActive == null ? active : newActive, createdAt, lastSignInAt);
  }

  public UserAccount signedInAt(Instant at) {
    return new UserAccount(userId, orgId, name, email, role, passwordHash, active, createdAt, at);
  }
}
