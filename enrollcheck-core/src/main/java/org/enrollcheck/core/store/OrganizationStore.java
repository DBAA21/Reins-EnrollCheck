package org.enrollcheck.core.store;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Organizations and the plugins each one has enabled (requirements section 4). Implementations: in memory for tests and
 * the CLI, PostgreSQL in enrollcheck-store (DS-03). Calls may block; actors call them on the blocking dispatcher.
 */
public interface OrganizationStore {

  /** Without a time zone (it then follows the platform default); the web app uses {@link #create(String, String)}. */
  default Organization create(String name) {
    return create(name, null);
  }

  /**
   * @param timeZone written as the new organization's time zone (DR-17: the platform default at creation); may be null
   * @throws DuplicateNameException when an organization has this name (case-insensitive)
   */
  Organization create(String name, String timeZone);

  /**
   * AC-03: creates the organization, enables {@code plugins} and creates its first Org admin, all or nothing, so a
   * failure never leaves an organization without an admin.
   *
   * @param firstAdmin builds the admin account for the new organization's id
   * @throws DuplicateNameException when an organization has this name (case-insensitive)
   * @throws UserStore.DuplicateEmailException when the admin's email is in use
   */
  default Organization createWithFirstAdmin(String name, Set<String> plugins,
      java.util.function.Function<OrgId, UserAccount> firstAdmin) {
    return createWithFirstAdmin(name, plugins, null, firstAdmin);
  }

  /** As {@link #createWithFirstAdmin(String, Set, java.util.function.Function)}, with the new organization's zone. */
  Organization createWithFirstAdmin(String name, Set<String> plugins, String timeZone,
      java.util.function.Function<OrgId, UserAccount> firstAdmin);

  Optional<Organization> find(OrgId orgId);

  /**
   * DR-16: whether the organization exists and is ACTIVE (not being deleted). A deleting organization's users can't
   * sign in or use their sessions, and new work for it is refused. The stores override this; the default, for test
   * doubles, treats every existing organization as active.
   */
  default boolean active(OrgId orgId) {
    return find(orgId).isPresent();
  }

  /** For platform admins only (AC-03); no packet data (TI-07). */
  List<Organization> all();

  /** The plugins this organization may review packets for (PI-01). */
  Set<String> enabledPlugins(OrgId orgId);

  void setPluginEnabled(OrgId orgId, String pluginId, boolean enabled);

  /** The organization's settings (M5 Settings screen, DR-17); empty when there is no such organization. */
  Optional<OrganizationSettings> settings(OrgId orgId);

  /**
   * Renames the organization and replaces its settings in one step: both change, or neither does (the Settings
   * screen saves them together). Concurrent saves: the last one wins. A rename that only changes case is allowed.
   *
   * @return false when there is no such organization (nothing changed)
   * @throws DuplicateNameException when another organization has this name (case-insensitive); nothing changed
   */
  boolean saveSettings(OrgId orgId, String name, OrganizationSettings settings);

  /** Another organization already has this name. */
  final class DuplicateNameException extends RuntimeException {
    public DuplicateNameException(String name) {
      super("An organization with this name already exists: " + name);
    }
  }
}
