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
  private final Map<OrgId, OrganizationSettings> settings = new ConcurrentHashMap<>();
  /** DR-16: organizations being deleted. */
  private final Set<OrgId> deleting = ConcurrentHashMap.newKeySet();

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
  public synchronized Organization create(String name, String timeZone) {
    if (orgs.values().stream().anyMatch(o -> o.name().equalsIgnoreCase(name))) {
      throw new DuplicateNameException(name);
    }
    var org = new Organization(OrgId.random(), name, clock.instant());
    orgs.put(org.orgId(), org);
    settings.put(org.orgId(), OrganizationSettings.zoneOnly(timeZone));
    return org;
  }

  @Override
  public Organization createWithFirstAdmin(String name, Set<String> plugins, String timeZone,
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
        settings.put(org.orgId(), OrganizationSettings.zoneOnly(timeZone));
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
  public synchronized Optional<OrganizationSettings> settings(OrgId orgId) {
    return orgs.containsKey(orgId) ? Optional.of(settings.getOrDefault(orgId, OrganizationSettings.NONE))
        : Optional.empty();
  }

  @Override
  public synchronized boolean saveSettings(OrgId orgId, String name, OrganizationSettings next) {
    Organization old = orgs.get(orgId);
    if (old == null) {
      return false;
    }
    // Another organization's name only: changing the case of one's own name is a rename like any other.
    if (orgs.values().stream().anyMatch(o -> !o.orgId().equals(orgId) && o.name().equalsIgnoreCase(name))) {
      throw new DuplicateNameException(name);
    }
    orgs.put(orgId, new Organization(orgId, name, old.createdAt()));
    settings.put(orgId, next);
    return true;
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

  @Override
  public boolean active(OrgId orgId) {
    return orgs.containsKey(orgId) && !deleting.contains(orgId);
  }

  /** DR-16: the organization becomes DELETING; false when there is none or it already is. */
  public synchronized boolean markDeleting(OrgId orgId) {
    return orgs.containsKey(orgId) && deleting.add(orgId);
  }

  /** DR-16: whether the organization is DELETING. */
  public boolean deleting(OrgId orgId) {
    return deleting.contains(orgId);
  }

  /**
   * DR-16: removes the organization, its plugins and settings; answers per kind how many. Removes nothing unless it is
   * DELETING.
   */
  public synchronized Map<String, Long> remove(OrgId orgId) {
    if (!deleting.contains(orgId) || !orgs.containsKey(orgId)) {
      return Map.of();
    }
    long plugs = plugins.getOrDefault(orgId, Set.of()).size();
    plugins.remove(orgId);
    settings.remove(orgId);
    orgs.remove(orgId);
    deleting.remove(orgId);
    return Map.of("organization_plugins", plugs, "organizations", 1L);
  }
}
