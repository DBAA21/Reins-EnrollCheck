package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Sign-in attempts in memory, for tests and the in-memory profile. Thread-safe. */
public final class InMemorySignInAttemptStore implements SignInAttemptStore {

  /** One stored attempt, as the table holds it. */
  public record Attempt(UUID id, String accountKey, String ipKey, Instant at, Outcome outcome) {}

  private final List<Attempt> attempts = new ArrayList<>();

  @Override
  public synchronized UUID start(String accountKey, String ipKey, Instant at, Instant purgeBefore) {
    attempts.removeIf(a -> a.at().isBefore(purgeBefore));
    UUID id = UUID.randomUUID();
    attempts.add(new Attempt(id, accountKey, ipKey, at, Outcome.PENDING));
    return id;
  }

  @Override
  public synchronized Counts counts(String accountKey, String ipKey, Instant since, UUID self) {
    List<Attempt> account = attempts.stream()
        .filter(a -> !a.id().equals(self) && a.accountKey().equals(accountKey) && counts(a, since, false))
        .toList();
    List<Attempt> ip = attempts.stream()
        .filter(a -> !a.id().equals(self) && Objects.equals(a.ipKey(), ipKey) && counts(a, since, true))
        .toList();
    return new Counts(account.size(), newest(account), ip.size(), newest(ip));
  }

  private static boolean counts(Attempt a, Instant since, boolean cleared) {
    return !a.at().isBefore(since) && (a.outcome() == Outcome.FAILED || a.outcome() == Outcome.PENDING
        || cleared && a.outcome() == Outcome.CLEARED);
  }

  private static Instant newest(List<Attempt> list) {
    return list.stream().map(Attempt::at).max(Comparator.naturalOrder()).orElse(null);
  }

  @Override
  public synchronized void finish(UUID attempt, Outcome outcome) {
    String account = attempts.stream().filter(a -> a.id().equals(attempt)).map(Attempt::accountKey).findFirst()
        .orElse(null);
    attempts.replaceAll(a -> a.id().equals(attempt) ? with(a, outcome)
        : outcome == Outcome.SUCCEEDED && a.accountKey().equals(account) && a.outcome() == Outcome.FAILED
        ? with(a, Outcome.CLEARED) : a);
  }

  private static Attempt with(Attempt a, Outcome outcome) {
    return new Attempt(a.id(), a.accountKey(), a.ipKey(), a.at(), outcome);
  }

  /** For tests: every stored attempt. */
  public synchronized List<Attempt> all() {
    return List.copyOf(attempts);
  }

  /** DR-16: removes the attempts of these accounts (their keys); answers how many. */
  public synchronized long removeAccounts(java.util.Collection<String> accountKeys) {
    int before = attempts.size();
    attempts.removeIf(a -> accountKeys.contains(a.accountKey()));
    return before - attempts.size();
  }
}
