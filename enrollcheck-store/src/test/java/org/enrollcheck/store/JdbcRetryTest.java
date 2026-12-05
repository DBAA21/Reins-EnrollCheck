package org.enrollcheck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.junit.jupiter.api.Test;

/** NFR-04: transient database failures are retried up to 3 times with backoff; others fail at once. No database. */
class JdbcRetryTest {

  /** A DataSource whose connections fail {@code failures} times with {@code state}, then work. */
  private static DataSource flaky(AtomicInteger calls, int failures, String state) {
    Connection ok = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
        new Class<?>[] {Connection.class}, (p, m, a) -> m.getName().equals("close") ? null : null);
    return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(), new Class<?>[] {DataSource.class},
        (p, m, a) -> {
          if (m.getName().equals("getConnection")) {
            if (calls.incrementAndGet() <= failures) {
              throw new SQLException("simulated", state);
            }
            return ok;
          }
          throw new UnsupportedOperationException(m.getName());
        });
  }

  @Test
  void aDroppedConnectionIsRetriedAndThenWorks() {
    var calls = new AtomicInteger();
    String result = new Jdbc(flaky(calls, 2, "08006")).withRetry(c -> "done");
    assertThat(result).isEqualTo("done");
    assertThat(calls).hasValue(3);
  }

  @Test
  void afterThreeAttemptsItFailsAsStoreUnavailable() {
    var calls = new AtomicInteger();
    assertThatThrownBy(() -> new Jdbc(flaky(calls, 5, "40001")).withRetry(c -> "never"))
        .isInstanceOf(StoreUnavailableException.class).hasMessageContaining("40001");
    assertThat(calls).hasValue(3);
  }

  @Test
  void aNonTransientFailureIsNotRetried() {
    var calls = new AtomicInteger();
    assertThatThrownBy(() -> new Jdbc(flaky(calls, 5, "23505")).withRetry(c -> "never"))
        .isInstanceOf(StoreUnavailableException.class);
    assertThat(calls).hasValue(1);
    assertThat(Jdbc.transientFailure(new SQLTransientConnectionException("x"))).isTrue();
    assertThat(Jdbc.transientFailure(new SQLException("x", "40P01"))).isTrue();
    assertThat(Jdbc.transientFailure(new SQLException("x", "42601"))).isFalse();
  }
}
