package org.enrollcheck.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.llm.ModelConnection;
import org.enrollcheck.core.llm.ModelRole;
import org.enrollcheck.core.store.ModelConnectionStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrgModelConnection;
import org.enrollcheck.core.util.Json;

/** Organizations' model connections on PostgreSQL (V6). Every statement filters by {@code org_id} (TI-01). */
public final class PgModelConnectionStore implements ModelConnectionStore {

  private final Jdbc jdbc;

  public PgModelConnectionStore(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

  @Override
  public Optional<OrgModelConnection> find(OrgId orgId, ModelRole role) {
    return jdbc.queryOne("select * from model_connections where org_id = ? and role = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setString(2, role.name());
    }, PgModelConnectionStore::row);
  }

  @Override
  public List<OrgModelConnection> list(OrgId orgId) {
    return jdbc.query("select * from model_connections where org_id = ? order by role",
        ps -> ps.setObject(1, orgId.value()), PgModelConnectionStore::row);
  }

  @Override
  public void save(OrgModelConnection c) {
    jdbc.update("insert into model_connections (id, org_id, role, provider, base_url, model_id, encrypted_key, "
        + "capabilities, tested_at, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?) "
        + "on conflict (org_id, role) do update set provider = excluded.provider, base_url = excluded.base_url, "
        + "model_id = excluded.model_id, encrypted_key = excluded.encrypted_key, "
        + "capabilities = excluded.capabilities, tested_at = excluded.tested_at, updated_at = excluded.updated_at",
        ps -> {
          ps.setObject(1, c.id());
          ps.setObject(2, c.orgId().value());
          ps.setString(3, c.role().name());
          ps.setString(4, c.provider());
          ps.setString(5, c.baseUrl());
          ps.setString(6, c.modelId());
          ps.setString(7, c.encryptedKey());
          ps.setString(8, json(c.capabilities()));
          ps.setTimestamp(9, Jdbc.ts(c.testedAt()));
          ps.setTimestamp(10, Jdbc.ts(c.updatedAt()));
        });
  }

  @Override
  public boolean delete(OrgId orgId, ModelRole role) {
    return jdbc.update("delete from model_connections where org_id = ? and role = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setString(2, role.name());
    }) > 0;
  }

  private static OrgModelConnection row(ResultSet rs) throws SQLException {
    ModelConnection.Capabilities caps;
    try {
      caps = Json.mapper().readValue(rs.getString("capabilities"), ModelConnection.Capabilities.class);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return new OrgModelConnection(rs.getObject("id", UUID.class), new OrgId(rs.getObject("org_id", UUID.class)),
        ModelRole.valueOf(rs.getString("role")), rs.getString("provider"), rs.getString("base_url"),
        rs.getString("model_id"), rs.getString("encrypted_key"), caps, Jdbc.instant(rs, "tested_at"),
        Jdbc.instant(rs, "updated_at"));
  }

  private static String json(Object value) {
    try {
      return Json.mapper().writeValueAsString(value);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
