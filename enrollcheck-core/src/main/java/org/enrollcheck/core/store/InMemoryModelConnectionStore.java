package org.enrollcheck.core.store;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.core.llm.ModelRole;

/** {@link ModelConnectionStore} in memory, for tests and the in-memory web profile (DS-03). */
public final class InMemoryModelConnectionStore implements ModelConnectionStore {

  private record Key(OrgId orgId, ModelRole role) {}

  private final Map<Key, OrgModelConnection> rows = new ConcurrentHashMap<>();

  @Override
  public Optional<OrgModelConnection> find(OrgId orgId, ModelRole role) {
    return Optional.ofNullable(rows.get(new Key(orgId, role)));
  }

  @Override
  public List<OrgModelConnection> list(OrgId orgId) {
    return rows.values().stream().filter(c -> c.orgId().equals(orgId))
        .sorted(Comparator.comparing(OrgModelConnection::role)).toList();
  }

  @Override
  public void save(OrgModelConnection c) {
    rows.put(new Key(c.orgId(), c.role()), c);
  }

  @Override
  public boolean delete(OrgId orgId, ModelRole role) {
    return rows.remove(new Key(orgId, role)) != null;
  }

  /** DR-16: removes the organization's connections; answers how many. */
  public long removeOrganization(OrgId orgId) {
    var mine = rows.keySet().stream().filter(k -> k.orgId().equals(orgId)).toList();
    mine.forEach(rows::remove);
    return mine.size();
  }

  /** DR-16: how many connections the organization still has. */
  public long rowsOf(OrgId orgId) {
    return rows.keySet().stream().filter(k -> k.orgId().equals(orgId)).count();
  }
}
