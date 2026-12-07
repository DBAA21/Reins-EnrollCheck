package org.enrollcheck.store;

import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.store.SignInAttemptStore;

/** DR-14 on PostgreSQL (V8). Only pseudonymous keys are stored; rows past the retention are purged on insert. */
public final class PgSignInAttemptStore implements SignInAttemptStore {

  private final Jdbc jdbc;

  public PgSignInAttemptStore(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

  @Override
  public UUID start(String accountKey, String ipKey, Instant at, Instant purgeBefore) {
    UUID id = UUID.randomUUID();
    jdbc.update("delete from sign_in_attempts where attempted_at < ?", ps -> ps.setTimestamp(1, Jdbc.ts(purgeBefore)));
    jdbc.update("insert into sign_in_attempts (id, account_key, ip_key, attempted_at, outcome) values (?, ?, ?, ?, "
        + "'PENDING') on conflict (id) do nothing", ps -> {
          ps.setObject(1, id);
          ps.setString(2, accountKey);
          ps.setString(3, ipKey);
          ps.setTimestamp(4, Jdbc.ts(at));
        });
    return id;
  }

  @Override
  public Counts counts(String accountKey, String ipKey, Instant since, UUID self) {
    return jdbc.queryOne("""
        with account as (
          select count(*) as n, max(attempted_at) as newest from sign_in_attempts
          where account_key = ? and id <> ? and attempted_at >= ? and outcome in ('FAILED', 'PENDING')),
        ip as (
          select count(*) as n, max(attempted_at) as newest from sign_in_attempts
          where ip_key = ? and id <> ? and attempted_at >= ? and outcome in ('FAILED', 'PENDING', 'CLEARED'))
        select account.n as account_n, account.newest as account_newest, ip.n as ip_n, ip.newest as ip_newest
        from account, ip""", ps -> {
          ps.setString(1, accountKey);
          ps.setObject(2, self);
          ps.setTimestamp(3, Jdbc.ts(since));
          ps.setString(4, ipKey);
          ps.setObject(5, self);
          ps.setTimestamp(6, Jdbc.ts(since));
        }, rs -> new Counts(rs.getInt("account_n"), Jdbc.instant(rs, "account_newest"), rs.getInt("ip_n"),
            Jdbc.instant(rs, "ip_newest"))).orElseThrow();
  }

  @Override
  public void finish(UUID attempt, Outcome outcome) {
    jdbc.update("update sign_in_attempts set outcome = ? where id = ?", ps -> {
      ps.setString(1, outcome.name());
      ps.setObject(2, attempt);
    });
    if (outcome == Outcome.SUCCEEDED) {
      // A success resets the account: its failures no longer count for it (they still do for the address).
      jdbc.update("update sign_in_attempts set outcome = 'CLEARED' where outcome = 'FAILED' and account_key = "
          + "(select account_key from sign_in_attempts where id = ?)", ps -> ps.setObject(1, attempt));
    }
  }
}
