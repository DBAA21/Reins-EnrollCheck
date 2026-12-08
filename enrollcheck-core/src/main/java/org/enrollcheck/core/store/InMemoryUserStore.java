package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** {@link UserStore} in memory, for unit tests and the CLI (DS-03). Thread-safe. */
public final class InMemoryUserStore implements UserStore {

  private final Map<UUID, UserAccount> users = new ConcurrentHashMap<>();

  @Override
  public UserAccount create(UserAccount user) {
    synchronized (this) {
      return createLocked(user);
    }
  }

  private UserAccount createLocked(UserAccount user) {
    if (findByEmail(user.email()).isPresent()) {
      throw new DuplicateEmailException(user.email());
    }
    users.put(user.userId(), user);
    return user;
  }

  @Override
  public Optional<UserAccount> findByEmail(String email) {
    String e = UserAccount.normalizeEmail(email);
    return users.values().stream().filter(u -> u.email().equals(e)).findFirst();
  }

  @Override
  public Optional<UserAccount> findById(UUID userId) {
    return Optional.ofNullable(users.get(userId));
  }

  @Override
  public boolean anyPlatformAdmin() {
    return users.values().stream().anyMatch(u -> u.role() == Role.PLATFORM_ADMIN);
  }

  @Override
  public List<UserAccount> list(OrgId orgId) {
    return users.values().stream().filter(u -> orgId.equals(u.orgId()))
        .sorted(Comparator.comparing(UserAccount::createdAt).thenComparing(UserAccount::email)).toList();
  }

  @Override
  public Optional<UserAccount> find(OrgId orgId, UUID userId) {
    return findById(userId).filter(u -> orgId.equals(u.orgId()));
  }

  @Override
  public synchronized Optional<UserAccount> update(OrgId orgId, UserAccount changed) {
    return find(orgId, changed.userId()).map(old -> {
      var next = old.withChanges(changed.name(), changed.role(), changed.active());
      users.put(next.userId(), next);
      return next;
    });
  }

  @Override
  public void recordSignIn(UUID userId, Instant at) {
    users.computeIfPresent(userId, (k, u) -> u.signedInAt(at));
  }

  /** DR-16: removes the organization's users; answers how many. */
  public synchronized long removeOrganization(OrgId orgId) {
    var mine = users.values().stream().filter(u -> orgId.equals(u.orgId())).map(UserAccount::userId).toList();
    mine.forEach(users::remove);
    return mine.size();
  }
}
