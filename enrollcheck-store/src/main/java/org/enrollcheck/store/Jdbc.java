package org.enrollcheck.store;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTransientException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.enrollcheck.core.store.StoreUnavailableException;

/**
 * Small JDBC helpers shared by the stores: parameterized statements only, and transient failures (a dropped
 * connection, a serialization conflict) retried up to 3 times with exponential backoff (NFR-04).
 */
final class Jdbc {

  @FunctionalInterface
  interface Binder {
    void bind(PreparedStatement ps) throws SQLException;
  }

  @FunctionalInterface
  interface RowMapper<T> {
    T map(ResultSet rs) throws SQLException;
  }

  @FunctionalInterface
  interface Work<T> {
    T run(Connection c) throws SQLException;
  }

  private static final int MAX_ATTEMPTS = 3;

  private final DataSource ds;

  Jdbc(DataSource ds) {
    this.ds = ds;
  }

  <T> List<T> query(String sql, Binder binder, RowMapper<T> mapper) {
    return withRetry(c -> {
      try (PreparedStatement ps = c.prepareStatement(sql)) {
        binder.bind(ps);
        try (ResultSet rs = ps.executeQuery()) {
          List<T> out = new ArrayList<>();
          while (rs.next()) {
            out.add(mapper.map(rs));
          }
          return out;
        }
      }
    });
  }

  <T> Optional<T> queryOne(String sql, Binder binder, RowMapper<T> mapper) {
    return query(sql, binder, mapper).stream().findFirst();
  }

  int update(String sql, Binder binder) {
    return withRetry(c -> {
      try (PreparedStatement ps = c.prepareStatement(sql)) {
        binder.bind(ps);
        return ps.executeUpdate();
      }
    });
  }

  <T> T withRetry(Work<T> work) {
    long delay = 100;
    for (int attempt = 1; ; attempt++) {
      try (Connection c = ds.getConnection()) {
        return work.run(c);
      } catch (SQLException e) {
        if (attempt >= MAX_ATTEMPTS || !transientFailure(e)) {
          throw unavailable(e);
        }
        try {
          Thread.sleep(delay);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
          throw unavailable(e);
        }
        delay *= 2;
      }
    }
  }

  /** Connection problems (08xxx), serialization failures (40001) and deadlocks (40P01). */
  static boolean transientFailure(SQLException e) {
    String state = e.getSQLState();
    return e instanceof SQLTransientException
        || state != null && (state.startsWith("08") || state.equals("40001") || state.equals("40P01"));
  }

  static boolean uniqueViolation(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SQLException se && "23505".equals(se.getSQLState())) {
        return true;
      }
    }
    return false;
  }

  /** Whether the unique violation is on the named constraint or index. */
  static boolean violated(Throwable e, String constraint) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SQLException se && "23505".equals(se.getSQLState()) && String.valueOf(se.getMessage())
          .contains(constraint)) {
        return true;
      }
    }
    return false;
  }

  static Timestamp ts(Instant i) {
    return i == null ? null : Timestamp.from(i);
  }

  static Instant instant(ResultSet rs, String column) throws SQLException {
    Timestamp t = rs.getTimestamp(column);
    return t == null ? null : t.toInstant();
  }

  static StoreUnavailableException unavailable(SQLException e) {
    return new StoreUnavailableException("Database error (SQL state " + e.getSQLState() + ")", e);
  }
}
