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
  private final Map<OrgId, Organization> orgs = new ConcurrentHashMap<>();
  private final Map<OrgId, Set<String>> plugins = new ConcurrentHashMap<>();

  public InMemoryOrganizationStore(Clock clock) {
    this.clock = clock;
  }

  @Override
  public Organization create(String name) {
    var org = new Organization(OrgId.random(), name, clock.instant());
    orgs.put(org.orgId(), org);
    return org;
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
