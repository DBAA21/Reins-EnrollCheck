package org.enrollcheck.core.store;

import java.util.List;
import java.util.Optional;
import org.enrollcheck.core.llm.ModelRole;

/** Organizations' own model connections (LM-03), one per organization and role; every call is org-scoped (TI-01). */
public interface ModelConnectionStore {

  Optional<OrgModelConnection> find(OrgId orgId, ModelRole role);

  List<OrgModelConnection> list(OrgId orgId);

  /** Inserts or replaces the organization's connection for its role. */
  void save(OrgModelConnection connection);

  /** Back to the platform default for that role; false when there was none. */
  boolean delete(OrgId orgId, ModelRole role);
}
