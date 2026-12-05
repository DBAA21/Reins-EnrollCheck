package org.enrollcheck.core.notify;

import java.util.List;
import java.util.Objects;
import org.enrollcheck.core.store.OrgId;

/**
 * One system email of an organization (DR-10): an escalation now, a password reset later. {@code key} names the
 * event it is about, so the same event never produces two notices (for example {@code escalation:<actionId>}).
 */
public record Notice(OrgId orgId, String key, String kind, List<String> to, String subject, String body,
    String packetId) {
  public Notice {
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(subject, "subject");
    Objects.requireNonNull(body, "body");
    to = List.copyOf(to);
  }
}
