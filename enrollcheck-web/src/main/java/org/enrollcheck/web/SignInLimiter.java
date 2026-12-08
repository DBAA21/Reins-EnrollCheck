package org.enrollcheck.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.enrollcheck.core.secrets.Pseudonymizer;
import org.enrollcheck.core.store.SignInAttemptStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * DR-14 (owner decision Q4, review findings 11-12): at most {@code account-limit} failed sign-ins per account and
 * {@code ip-limit} per client address in {@code window}; past that, sign-in is refused for the rest of the lockout
 * without checking the password. An unknown email is limited exactly like a known one. A success resets the account's
 * count (not the address's).
 *
 * <p>The attempt is recorded before anything is counted, so parallel attempts count each other. Emails and addresses
 * are stored only as HMAC pseudonyms with the server key ({@code ENROLLCHECK_SIGN_IN_KEY}, required in prod) and are
 * never logged. The address is the request's remote address, which Tomcat has already resolved from trusted proxies'
 * forwarded headers (DR-08).
 */
@Component
public class SignInLimiter {

  /** What a locked-out caller reads (with a Retry-After header). */
  static final String LOCKED = "Too many sign-in attempts. Wait 15 minutes, then try again.";
  /** Outside prod, without ENROLLCHECK_SIGN_IN_KEY. Prod refuses to start without the real key (RequiredSettings). */
  static final String DEV_KEY = "dev-and-test-only-sign-in-key";

  /** The outcome of starting an attempt. */
  public sealed interface Start {}

  /** Go on and check the password; then report {@link #succeeded} or {@link #failed}. */
  public record Allowed(UUID attempt) implements Start {}

  /** Refused; the password is not checked. */
  public record Locked(Duration retryAfter) implements Start {}

  private final SignInAttemptStore store;
  private final Pseudonymizer keys;
  private final Clock clock;
  private final int accountLimit;
  private final int ipLimit;
  private final Duration window;
  private final Duration retention;

  public SignInLimiter(SignInAttemptStore store, Clock clock,
      @Value("${enrollcheck.web.sign-in.key:}") String key,
      @Value("${enrollcheck.web.sign-in.account-limit:5}") int accountLimit,
      @Value("${enrollcheck.web.sign-in.ip-limit:100}") int ipLimit,
      @Value("${enrollcheck.web.sign-in.window:15m}") Duration window,
      @Value("${enrollcheck.web.sign-in.retention:24h}") Duration retention) {
    this.store = store;
    this.clock = clock;
    this.keys = new Pseudonymizer(key == null || key.isBlank() ? DEV_KEY : key);
    this.accountLimit = accountLimit;
    this.ipLimit = ipLimit;
    this.window = window;
    this.retention = retention;
  }

  /** Records the attempt, then decides whether it may go on. */
  public Start begin(String email, String remoteAddress) {
    Instant now = clock.instant();
    String account = accountKey(email);
    String ip = keys.of("ip:" + (remoteAddress == null ? "" : remoteAddress));
    UUID id = store.start(account, ip, now, now.minus(retention));
    var c = store.counts(account, ip, now.minus(window), id);
    Instant until = null;
    if (c.accountFailures() >= accountLimit && c.accountNewest() != null) {
      until = c.accountNewest().plus(window);
    }
    if (c.ipFailures() >= ipLimit && c.ipNewest() != null) {
      Instant ipUntil = c.ipNewest().plus(window);
      until = until == null || ipUntil.isAfter(until) ? ipUntil : until;
    }
    if (until != null) {
      store.finish(id, SignInAttemptStore.Outcome.LOCKED);
      Duration left = Duration.between(now, until);
      return new Locked(left.compareTo(Duration.ofSeconds(1)) < 0 ? Duration.ofSeconds(1) : left);
    }
    return new Allowed(id);
  }

  /**
   * The pseudonym an email's attempts are stored under (the lower-cased, stripped email). DR-16 deletes a deleted
   * organization's users' attempts by it.
   */
  public String accountKey(String email) {
    return keys.of("email:" + (email == null ? "" : email.strip().toLowerCase(Locale.ROOT)));
  }

  public void succeeded(Allowed a) {
    store.finish(a.attempt(), SignInAttemptStore.Outcome.SUCCEEDED);
  }

  public void failed(Allowed a) {
    store.finish(a.attempt(), SignInAttemptStore.Outcome.FAILED);
  }
}
