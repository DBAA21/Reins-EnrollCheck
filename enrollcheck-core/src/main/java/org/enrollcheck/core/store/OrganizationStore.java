package org.enrollcheck.core.store;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Organizations and the plugins each one has enabled (requirements section 4). Implementations: in memory for tests and
 * the CLI, PostgreSQL in enrollcheck-store (DS-03). Calls may block; actors call them on the blocking dispatcher.
 */
public interface OrganizationStore {

  Organization create(String name);

  Optional<Organization> find(OrgId orgId);

  /** For platform admins only (AC-03); no packet data (TI-07). */
  List<Organization> all();

  /** The plugins this organization may review packets for (PI-01). */
  Set<String> enabledPlugins(OrgId orgId);

  void setPluginEnabled(OrgId orgId, String pluginId, boolean enabled);
}
