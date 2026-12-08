package org.enrollcheck.store;

import java.sql.Connection;
import java.sql.SQLException;

/** One transaction on a connection: commit on success, roll back on any failure, autocommit restored after. */
final class Pg {

  private Pg() {}

  static <T> T inTransaction(Connection c, Jdbc.Work<T> work) throws SQLException {
    c.setAutoCommit(false);
    try {
      T out = work.run(c);
      c.commit();
      return out;
    } catch (SQLException | RuntimeException e) {
      try {
        c.rollback();
      } catch (SQLException ignored) {
        // the server rolls back a broken connection's transaction
      }
      throw e;
    } finally {
      try {
        c.setAutoCommit(true);
      } catch (SQLException ignored) {
        // dropped by the pool
      }
    }
  }
}
