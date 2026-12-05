package org.enrollcheck.web;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.enrollcheck.core.store.UserStore;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Creating accounts, the same way everywhere (AC-01..AC-03): the platform admin at first start, the seed, a platform
 * admin creating an organization's first admin, and an Org admin adding users. Checks the fields with plain messages
 * and stores only a bcrypt hash of the password.
 */
@Service
public class AccountService {

  /** Long enough that a guessed password is unlikely; no other composition rules (NIST 800-63B). */
  public static final int MIN_PASSWORD = 12;

  /** The session table keeps the email as its principal name, in at most 100 characters (Spring Session JDBC). */
  public static final int MAX_EMAIL = 100;

  private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

  private final UserStore users;
  private final PasswordEncoder encoder;
  private final Clock clock;

  public AccountService(UserStore users, PasswordEncoder encoder, Clock clock) {
    this.users = users;
    this.encoder = encoder;
    this.clock = clock;
  }

  /** One sentence per problem, empty when the fields are fine. */
  public static List<String> problems(String name, String email, String password) {
    List<String> out = new ArrayList<>();
    if (name == null || name.isBlank()) {
      out.add("Enter the person's name.");
    }
    if (email == null || !EMAIL.matcher(email.strip()).matches()) {
      out.add("Enter a valid email address.");
    } else if (email.strip().length() > MAX_EMAIL) {
      out.add("The email address can have at most " + MAX_EMAIL + " characters.");
    }
    if (password == null || password.length() < MIN_PASSWORD) {
      out.add("The password needs at least " + MIN_PASSWORD + " characters.");
    }
    return out;
  }

  /**
   * @throws InvalidInputException with the field problems
   * @throws ConflictException when the email is already used
   */
  public UserAccount create(OrgId orgId, String name, String email, Role role, String password) {
    var account = prepare(orgId, name, email, role, password);
    try {
      return users.create(account);
    } catch (UserStore.DuplicateEmailException e) {
      throw new ConflictException("An account with this email already exists.");
    }
  }

  /**
   * A checked account with a hashed password, not yet saved (for a store call that saves it with other rows).
   *
   * @throws InvalidInputException with the field problems
   */
  public UserAccount prepare(OrgId orgId, String name, String email, Role role, String password) {
    var problems = problems(name, email, password);
    if (!problems.isEmpty()) {
      throw new InvalidInputException(problems);
    }
    return new UserAccount(UUID.randomUUID(), orgId, name.strip(), email, role, encoder.encode(password), true,
        clock.instant(), null);
  }
}
