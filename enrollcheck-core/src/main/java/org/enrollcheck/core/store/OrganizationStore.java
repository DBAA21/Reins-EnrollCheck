package org.enrollcheck.core.store;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Organizations and the plugins each one has enabled (requirements section 4). Implementations: in memory for tests and
 * the CLI, PostgreSQL in enrollcheck-store (DS-03). Calls may block; actors call them on the blocking dispatcher.
 */
public interface OrganizationStore {

  /** @throws DuplicateNameException when an organization has this name (case-insensitive) */
  Organization create(String name);

  /**
   * AC-03: creates the organization, enables {@code plugins} and creates its first Org admin, all or nothing, so a
   * failure never leaves an organization without an admin.
   *
   * @param firstAdmin builds the admin account for the new organization's id
   * @throws DuplicateNameException when an organization has this name (case-insensitive)
   * @throws UserStore.DuplicateEmailException when the admin's email is in use
   */
  Organization createWithFirstAdmin(String name, Set<String> plugins,
      java.util.function.Function<OrgId, UserAccount> firstAdmin);

  Optional<Organization> find(OrgId orgId);

  /** For platform admins only (AC-03); no packet data (TI-07). */
  List<Organization> all();

  /** The plugins this organization may review packets for (PI-01). */
  Set<String> enabledPlugins(OrgId orgId);

  void setPluginEnabled(OrgId orgId, String pluginId, boolean enabled);

  /** Another organization already has this name. */
  final class DuplicateNameException extends RuntimeException {
    public DuplicateNameException(String name) {
      super("An organization with this name already exists: " + name);
    }
  }
}
