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
