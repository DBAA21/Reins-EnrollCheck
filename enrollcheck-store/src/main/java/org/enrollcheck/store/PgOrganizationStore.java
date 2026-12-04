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
import org.enrollcheck.core.store.OrganizationStore;

/** {@link OrganizationStore} on PostgreSQL (tables {@code organizations}, {@code organization_plugins}). */
public final class PgOrganizationStore implements OrganizationStore {

  private final Jdbc jdbc;
  private final Clock clock;

  public PgOrganizationStore(DataSource ds, Clock clock) {
    this.jdbc = new Jdbc(ds);
    this.clock = clock;
  }

  @Override
  public Organization create(String name) {
    var org = new Organization(OrgId.random(), name, clock.instant());
    jdbc.update("insert into organizations (id, name, created_at) values (?, ?, ?)", ps -> {
      ps.setObject(1, org.orgId().value());
      ps.setString(2, org.name());
      ps.setTimestamp(3, Jdbc.ts(org.createdAt()));
    });
    return org;
  }

  @Override
  public Optional<Organization> find(OrgId orgId) {
    return jdbc.queryOne("select id, name, created_at from organizations where id = ?",
        ps -> ps.setObject(1, orgId.value()), PgOrganizationStore::row);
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
