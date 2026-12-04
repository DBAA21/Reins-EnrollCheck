package org.enrollcheck.core.store;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** {@link OrganizationStore} in memory, for unit tests and the CLI (DS-03). Thread-safe. */
public final class InMemoryOrganizationStore implements OrganizationStore {

  private final Clock clock;
  private final InMemoryUserStore users;
  private final Map<OrgId, Organization> orgs = new ConcurrentHashMap<>();
  private final Map<OrgId, Set<String>> plugins = new ConcurrentHashMap<>();

  /** Without users: {@link #createWithFirstAdmin} is then unavailable. */
  public InMemoryOrganizationStore(Clock clock) {
    this(clock, null);
  }

  /** {@code users}: where {@link #createWithFirstAdmin} puts the first admin, in the same step. */
  public InMemoryOrganizationStore(Clock clock, InMemoryUserStore users) {
    this.clock = clock;
    this.users = users;
  }

  @Override
  public synchronized Organization create(String name) {
    if (orgs.values().stream().anyMatch(o -> o.name().equalsIgnoreCase(name))) {
      throw new DuplicateNameException(name);
    }
    var org = new Organization(OrgId.random(), name, clock.instant());
    orgs.put(org.orgId(), org);
    return org;
  }

  @Override
  public Organization createWithFirstAdmin(String name, Set<String> plugins,
      java.util.function.Function<OrgId, UserAccount> firstAdmin) {
    if (users == null) {
      throw new IllegalStateException("this store was built without a user store");
    }
    synchronized (users) {
      synchronized (this) {
        if (orgs.values().stream().anyMatch(o -> o.name().equalsIgnoreCase(name))) {
          throw new DuplicateNameException(name);
        }
        var org = new Organization(OrgId.random(), name, clock.instant());
        UserAccount admin = firstAdmin.apply(org.orgId());
        if (users.findByEmail(admin.email()).isPresent()) {
          throw new UserStore.DuplicateEmailException(admin.email());
        }
        orgs.put(org.orgId(), org);
        plugins.forEach(p -> setPluginEnabled(org.orgId(), p, true));
        users.create(admin);
        return org;
      }
    }
  }

  @Override
  public Optional<Organization> find(OrgId orgId) {
    return Optional.ofNullable(orgs.get(orgId));
  }

  @Override
  public List<Organization> all() {
    return orgs.values().stream().sorted(Comparator.comparing(Organization::createdAt)).toList();
  }

  @Override
  public Set<String> enabledPlugins(OrgId orgId) {
    return Set.copyOf(plugins.getOrDefault(orgId, Set.of()));
  }

  @Override
  public void setPluginEnabled(OrgId orgId, String pluginId, boolean enabled) {
    if (!orgs.containsKey(orgId)) {
      throw new IllegalArgumentException("no organization " + orgId);
    }
    plugins.compute(orgId, (k, old) -> {
      Set<String> next = old == null ? ConcurrentHashMap.newKeySet() : old;
      if (enabled) {
        next.add(pluginId);
      } else {
        next.remove(pluginId);
      }
      return next;
    });
  }
}
