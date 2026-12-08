package org.enrollcheck.store;

import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Organization;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.enrollcheck.core.store.UserAccount;

/** {@link OrganizationStore} on PostgreSQL (tables {@code organizations}, {@code organization_plugins}). */
public final class PgOrganizationStore implements OrganizationStore {

  private static final String INSERT =
      "insert into organizations (id, name, created_at, time_zone) values (?, ?, ?, ?)";

  private final Jdbc jdbc;
  private final Clock clock;

  public PgOrganizationStore(DataSource ds, Clock clock) {
    this.jdbc = new Jdbc(ds);
    this.clock = clock;
  }

  @Override
  public Organization create(String name, String timeZone) {
    var org = new Organization(OrgId.random(), name, clock.instant());
    try {
      jdbc.update(INSERT, ps -> {
        ps.setObject(1, org.orgId().value());
        ps.setString(2, org.name());
        ps.setTimestamp(3, Jdbc.ts(org.createdAt()));
        ps.setString(4, timeZone);
      });
    } catch (StoreUnavailableException e) {
      if (Jdbc.uniqueViolation(e)) {
        throw new DuplicateNameException(name);
      }
      throw e;
    }
    return org;
  }

  /** One transaction: the organization, its plugins and its first admin, or nothing (AC-03). */
  @Override
  public Organization createWithFirstAdmin(String name, Set<String> plugins, String timeZone,
      java.util.function.Function<OrgId, UserAccount> firstAdmin) {
    var org = new Organization(OrgId.random(), name, clock.instant());
    UserAccount admin = firstAdmin.apply(org.orgId());
    try {
      jdbc.withRetry(c -> {
        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
          try (var ps = c.prepareStatement(INSERT)) {
            ps.setObject(1, org.orgId().value());
            ps.setString(2, org.name());
            ps.setTimestamp(3, Jdbc.ts(org.createdAt()));
            ps.setString(4, timeZone);
            ps.executeUpdate();
          }
          try (var ps = c.prepareStatement(
              "insert into organization_plugins (id, org_id, plugin_id, enabled_at) values (?, ?, ?, ?)")) {
            for (String p : plugins) {
              ps.setObject(1, UUID.randomUUID());
              ps.setObject(2, org.orgId().value());
              ps.setString(3, p);
              ps.setTimestamp(4, Jdbc.ts(org.createdAt()));
              ps.addBatch();
            }
            ps.executeBatch();
          }
          PgUserStore.insert(c, admin);
          c.commit();
          return null;
        } catch (java.sql.SQLException e) {
          c.rollback();
          throw e;
        } finally {
          c.setAutoCommit(auto);
        }
      });
    } catch (StoreUnavailableException e) {
      if (!Jdbc.uniqueViolation(e)) {
        throw e;
      }
      // A retry after a dropped connection can meet its own committed first attempt: that's success.
      if (find(org.orgId()).isPresent()) {
        return org;
      }
      if (Jdbc.violated(e, "organizations_name_key")) {
        throw new DuplicateNameException(name);
      }
      throw new org.enrollcheck.core.store.UserStore.DuplicateEmailException(admin.email());
    }
    return org;
  }

  @Override
  public Optional<Organization> find(OrgId orgId) {
    return jdbc.queryOne("select id, name, created_at from organizations where id = ?",
        ps -> ps.setObject(1, orgId.value()), PgOrganizationStore::row);
  }

  /** DR-16: exists and is not being deleted. */
  @Override
  public boolean active(OrgId orgId) {
    return jdbc.queryOne("select 1 from organizations where id = ? and lifecycle = 'ACTIVE'",
        ps -> ps.setObject(1, orgId.value()), rs -> true).isPresent();
  }

  @Override
  public Optional<OrganizationSettings> settings(OrgId orgId) {
    return jdbc.queryOne("select email_sender_name, escalation_contact_name, escalation_contact_email, time_zone, "
        + "settings_updated_at, settings_updated_by from organizations where id = ?",
        ps -> ps.setObject(1, orgId.value()),
        rs -> new OrganizationSettings(rs.getString("email_sender_name"), rs.getString("escalation_contact_name"),
            rs.getString("escalation_contact_email"), rs.getString("time_zone"),
            Jdbc.instant(rs, "settings_updated_at"), rs.getObject("settings_updated_by", UUID.class)));
  }

  /** One UPDATE: the name and every setting change together, or nothing does (a duplicate name changes nothing). */
  @Override
  public boolean saveSettings(OrgId orgId, String name, OrganizationSettings s) {
    try {
      return jdbc.update("update organizations set name = ?, email_sender_name = ?, escalation_contact_name = ?, "
          + "escalation_contact_email = ?, time_zone = ?, settings_updated_at = ?, settings_updated_by = ? "
          + "where id = ?", ps -> {
            ps.setString(1, name);
            ps.setString(2, s.emailSenderName());
            ps.setString(3, s.escalationContactName());
            ps.setString(4, s.escalationContactEmail());
            ps.setString(5, s.timeZone());
            ps.setTimestamp(6, Jdbc.ts(s.updatedAt()));
            ps.setObject(7, s.updatedBy());
            ps.setObject(8, orgId.value());
          }) == 1;
    } catch (StoreUnavailableException e) {
      // A unique violation is not transient, so it was not retried: the name belongs to another organization.
      if (Jdbc.violated(e, "organizations_name_key")) {
        throw new DuplicateNameException(name);
      }
      throw e;
    }
  }

  @Override
  public List<Organization> all() {
    return jdbc.query("select id, name, created_at from organizations order by created_at, name", ps -> { },
        PgOrganizationStore::row);
  }

  @Override
  public Set<String> enabledPlugins(OrgId orgId) {
    return new LinkedHashSet<>(jdbc.query(
        "select plugin_id from organization_plugins where org_id = ? order by plugin_id",
        ps -> ps.setObject(1, orgId.value()), rs -> rs.getString(1)));
  }

  @Override
  public void setPluginEnabled(OrgId orgId, String pluginId, boolean enabled) {
    if (enabled) {
      jdbc.update("insert into organization_plugins (id, org_id, plugin_id, enabled_at) values (?, ?, ?, ?) "
          + "on conflict (org_id, plugin_id) do nothing", ps -> {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, orgId.value());
            ps.setString(3, pluginId);
            ps.setTimestamp(4, Jdbc.ts(clock.instant()));
          });
    } else {
      jdbc.update("delete from organization_plugins where org_id = ? and plugin_id = ?", ps -> {
        ps.setObject(1, orgId.value());
        ps.setString(2, pluginId);
      });
    }
  }

  private static Organization row(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Organization(new OrgId(rs.getObject("id", UUID.class)), rs.getString("name"),
        Jdbc.instant(rs, "created_at"));
  }
}
