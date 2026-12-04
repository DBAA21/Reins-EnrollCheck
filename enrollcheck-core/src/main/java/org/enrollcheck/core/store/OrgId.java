package org.enrollcheck.core.store;

import java.util.Objects;
import java.util.UUID;

/**
 * One organization, the unit of data isolation (requirements section 4, TI-01). Every org-owned store call takes an
 * {@code OrgId} first, so filtering by organization happens in one place. The web tier builds it only from the
 * signed-in user's session, never from a request (TI-02).
 */
public record OrgId(UUID value) {

  public OrgId {
    Objects.requireNonNull(value, "value");
  }

  /**
   * The organization of runs that have no tenants: the CLI, the evaluation harness and tests (requirements FR-24 puts
   * eval in its own organization; until the CLI stores into PostgreSQL, this fixed id stands in for it).
   */
  public static final OrgId DEVELOPER = new OrgId(UUID.fromString("00000000-0000-0000-0000-000000000001"));

  public static OrgId of(String uuid) {
    return new OrgId(UUID.fromString(uuid));
  }

  public static OrgId random() {
    return new OrgId(UUID.randomUUID());
  }

  @Override
  public String toString() {
    return value.toString();
  }
}
