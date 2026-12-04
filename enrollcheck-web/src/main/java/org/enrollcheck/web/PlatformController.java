package org.enrollcheck.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.store.Organization;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * AC-03: a platform admin creates organizations, each with its first Org admin. Platform admin role only (AC-04). It
 * shows organizations only, never their packets or knowledge (TI-07).
 */
@RestController
@RequestMapping("/api/platform/organizations")
public class PlatformController {

  /** As agreed with the frontend (F3): counts and plugin ids only, no packet or knowledge contents (TI-07). */
  public record OrganizationView(String orgId, String name, Instant createdAt, int userCount,
      List<String> enabledPluginIds) {}

  public record FirstAdmin(String name, String email, String password) {}

  public record NewOrganization(String name, FirstAdmin admin) {}

  private final OrganizationStore orgs;
  private final UserStore users;
  private final AccountService accounts;
  private final ReviewService reviews;

  public PlatformController(OrganizationStore orgs, UserStore users, AccountService accounts, ReviewService reviews) {
    this.orgs = orgs;
    this.users = users;
    this.accounts = accounts;
    this.reviews = reviews;
  }

  @GetMapping
  public List<OrganizationView> list() {
    return orgs.all().stream().map(this::view).toList();
  }

  private OrganizationView view(Organization o) {
    return new OrganizationView(o.orgId().toString(), o.name(), o.createdAt(), users.list(o.orgId()).size(),
        orgs.enabledPlugins(o.orgId()).stream().sorted().toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public OrganizationView create(@RequestBody(required = false) NewOrganization body) {
    List<String> problems = new ArrayList<>();
    if (body == null || body.name() == null || body.name().isBlank()) {
      problems.add("Enter the organization's name.");
    }
    FirstAdmin admin = body == null || body.admin() == null ? new FirstAdmin(null, null, null) : body.admin();
    problems.addAll(AccountService.problems(admin.name(), admin.email(), admin.password()));
    if (!problems.isEmpty()) {
      throw new InvalidInputException(problems);
    }
    String name = body.name().strip();
    if (orgs.all().stream().anyMatch(o -> o.name().equalsIgnoreCase(name))) {
      throw new ConflictException("An organization with this name already exists.");
    }
    if (users.findByEmail(admin.email()).isPresent()) {
      throw new ConflictException("An account with this email already exists.");
    }
    var org = orgs.create(name);
    // Until Org admins choose on the Domains screen (PI-01), a new organization starts with every installed plugin.
    reviews.registry().ids().forEach(id -> orgs.setPluginEnabled(org.orgId(), id, true));
    accounts.create(org.orgId(), admin.name(), admin.email(), Role.ORG_ADMIN, admin.password());
    return view(org);
  }
}
