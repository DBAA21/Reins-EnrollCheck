package org.enrollcheck.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.enrollcheck.core.store.UserAccount;
import org.enrollcheck.core.store.UserStore;

/** {@link UserStore} on PostgreSQL (table {@code users}). Every org-scoped statement filters by {@code org_id}. */
public final class PgUserStore implements UserStore {

  private static final String COLUMNS =
      "id, org_id, name, email, role, password_hash, active, created_at, last_sign_in_at";

  private final Jdbc jdbc;

  public PgUserStore(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

  @Override
  public UserAccount create(UserAccount u) {
    try {
      jdbc.withRetry(c -> {
        insert(c, u);
        return null;
      });
    } catch (StoreUnavailableException e) {
      if (Jdbc.uniqueViolation(e)) {
        // A retry after a dropped connection can meet the row its own first attempt wrote: that's success.
        if (findById(u.userId()).filter(x -> x.email().equals(u.email())).isPresent()) {
          return u;
        }
        throw new DuplicateEmailException(u.email());
      }
      throw e;
    }
    return u;
  }

  /** One user row, on the caller's connection (and transaction). */
  static void insert(java.sql.Connection c, UserAccount u) throws SQLException {
    try (var ps = c.prepareStatement("insert into users (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setObject(1, u.userId());
      ps.setObject(2, u.orgId() == null ? null : u.orgId().value());
      ps.setString(3, u.name());
      ps.setString(4, u.email());
      ps.setString(5, u.role().name());
      ps.setString(6, u.passwordHash());
      ps.setBoolean(7, u.active());
      ps.setTimestamp(8, Jdbc.ts(u.createdAt()));
      ps.setTimestamp(9, Jdbc.ts(u.lastSignInAt()));
      ps.executeUpdate();
    }
  }

  @Override
  public Optional<UserAccount> findByEmail(String email) {
    return jdbc.queryOne("select " + COLUMNS + " from users where lower(email) = ?",
        ps -> ps.setString(1, UserAccount.normalizeEmail(email)), PgUserStore::row);
  }

  @Override
  public Optional<UserAccount> findById(UUID userId) {
    return jdbc.queryOne("select " + COLUMNS + " from users where id = ?", ps -> ps.setObject(1, userId),
        PgUserStore::row);
  }

  @Override
  public boolean anyPlatformAdmin() {
    return !jdbc.query("select 1 from users where role = 'PLATFORM_ADMIN' limit 1", ps -> { }, rs -> 1).isEmpty();
  }

  @Override
  public List<UserAccount> list(OrgId orgId) {
    return jdbc.query("select " + COLUMNS + " from users where org_id = ? order by created_at, email",
        ps -> ps.setObject(1, orgId.value()), PgUserStore::row);
  }

  @Override
  public Optional<UserAccount> find(OrgId orgId, UUID userId) {
    return jdbc.queryOne("select " + COLUMNS + " from users where org_id = ? and id = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setObject(2, userId);
    }, PgUserStore::row);
  }

  @Override
  public Optional<UserAccount> update(OrgId orgId, UserAccount changed) {
    int n = jdbc.update("update users set name = ?, role = ?, active = ? where org_id = ? and id = ?", ps -> {
      ps.setString(1, changed.name());
      ps.setString(2, changed.role().name());
      ps.setBoolean(3, changed.active());
      ps.setObject(4, orgId.value());
      ps.setObject(5, changed.userId());
    });
    return n == 0 ? Optional.empty() : find(orgId, changed.userId());
  }

  @Override
  public void recordSignIn(UUID userId, Instant at) {
    jdbc.update("update users set last_sign_in_at = ? where id = ?", ps -> {
      ps.setTimestamp(1, Jdbc.ts(at));
      ps.setObject(2, userId);
    });
  }

  private static UserAccount row(ResultSet rs) throws SQLException {
    UUID org = rs.getObject("org_id", UUID.class);
    return new UserAccount(rs.getObject("id", UUID.class), org == null ? null : new OrgId(org), rs.getString("name"),
        rs.getString("email"), Role.valueOf(rs.getString("role")), rs.getString("password_hash"),
        rs.getBoolean("active"), Jdbc.instant(rs, "created_at"), Jdbc.instant(rs, "last_sign_in_at"));
  }
}
