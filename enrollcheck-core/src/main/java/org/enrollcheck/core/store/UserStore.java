package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * User accounts (requirements section 4). Sign-in looks a user up by email across organizations, because the email is
 * what a person types; every other read or change is scoped to one organization (TI-01), so an Org admin can never
 * reach another organization's users (AC-03).
 */
public interface UserStore {

  /** @throws DuplicateEmailException when the email is already in use */
  UserAccount create(UserAccount user);

  /** Sign-in only: the account with this email, in any organization. */
  Optional<UserAccount> findByEmail(String email);

  /** The signed-in user, by id from the session. */
  Optional<UserAccount> findById(UUID userId);

  boolean anyPlatformAdmin();

  List<UserAccount> list(OrgId orgId);

  Optional<UserAccount> find(OrgId orgId, UUID userId);

  /** Saves name, role and active of a user of this organization; empty when it has no such user. */
  Optional<UserAccount> update(OrgId orgId, UserAccount changed);

  void recordSignIn(UUID userId, Instant at);

  /** The email is already used by another account. */
  final class DuplicateEmailException extends RuntimeException {
    public DuplicateEmailException(String email) {
      super("An account with this email already exists: " + email);
    }
  }
}
