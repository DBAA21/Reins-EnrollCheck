package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Objects;

/** One customer organization (requirements section 2). */
public record Organization(OrgId orgId, String name, Instant createdAt) {

  public Organization {
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(createdAt, "createdAt");
  }
}
