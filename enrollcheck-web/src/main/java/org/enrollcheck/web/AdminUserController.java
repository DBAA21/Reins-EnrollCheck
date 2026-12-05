package org.enrollcheck.web;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.enrollcheck.core.store.UserStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * AC-03, AC-06 (API): an Org admin lists, adds and changes the users of their own organization only. Org admin role
 * only (AC-04, SecurityConfig). Shapes as agreed with the frontend (F2).
 */
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

  public record AdminUser(String userId, String name, String email, String role, boolean active,
      Instant lastSignInAt) {
    static AdminUser of(UserAccount u) {
      return new AdminUser(u.userId().toString(), u.name(), u.email(), u.role().name(), u.active(), u.lastSignInAt());
    }
  }

  public record NewUser(String name, String email, String role, String password) {}

  public record Change(String name, String role, Boolean active) {}

  private final UserStore users;
  private final AccountService accounts;

  public AdminUserController(UserStore users, AccountService accounts) {
    this.users = users;
    this.accounts = accounts;
  }

  @GetMapping
  public List<AdminUser> list(Principal principal) {
    return users.list(CurrentOrg.of(principal)).stream().map(AdminUser::of).toList();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public AdminUser create(@RequestBody(required = false) NewUser body, Principal principal) {
    var org = CurrentOrg.of(principal);
    if (body == null) {
      throw new InvalidInputException(List.of("Enter the person's name, email, role and a first password."));
    }
    Role role = orgRole(body.role());
    return AdminUser.of(accounts.create(org, body.name(), body.email(), role, body.password()));
  }

  @PostMapping("/{userId}")
  public AdminUser change(@PathVariable("userId") String userId, @RequestBody(required = false) Change body,
      Principal principal) {
    var org = CurrentOrg.of(principal);
    var me = CurrentOrg.user(principal);
    UUID id = parse(userId);
    // Another organization's user is simply not found here (AC-03).
    UserAccount old = users.find(org, id).orElseThrow(() -> new NotFoundException("There is no such user."));
    if (body == null) {
      return AdminUser.of(old);
    }
    if (body.name() != null && body.name().isBlank()) {
      throw new InvalidInputException(List.of("Enter the person's name."));
    }
    Role role = body.role() == null ? null : orgRole(body.role());
    boolean demoted = old.role() == Role.ORG_ADMIN && role == Role.STAFF;
    boolean disabled = old.active() && Boolean.FALSE.equals(body.active());
    if ((demoted || disabled) && me.userId().equals(id)) {
      throw new ConflictException("You can't disable or demote your own account.");
    }
    // Only an active Org admin counts: demoting or keeping a disabled one never removes the last active admin.
    if ((demoted || disabled) && old.active() && old.role() == Role.ORG_ADMIN && activeAdmins(old) <= 1) {
      throw new ConflictException("This is the last active Org admin. Make someone else an Org admin first.");
    }
    var changed = old.withChanges(body.name() == null ? null : body.name().strip(), role, body.active());
    return AdminUser.of(users.update(org, changed).orElseThrow(() -> new NotFoundException("There is no such user.")));
  }

  private long activeAdmins(UserAccount anyUserOfOrg) {
    return users.list(anyUserOfOrg.orgId()).stream().filter(u -> u.active() && u.role() == Role.ORG_ADMIN).count();
  }

  /** An organization's users are Org admins or Staff; platform admins are made only from the environment (AC-02). */
  private static Role orgRole(String role) {
    if ("ORG_ADMIN".equals(role)) {
      return Role.ORG_ADMIN;
    }
    if ("STAFF".equals(role)) {
      return Role.STAFF;
    }
    throw new InvalidInputException(List.of("Choose a role: Org admin or Staff."));
  }

  private static UUID parse(String id) {
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      throw new NotFoundException("There is no such user.");
    }
  }
}
