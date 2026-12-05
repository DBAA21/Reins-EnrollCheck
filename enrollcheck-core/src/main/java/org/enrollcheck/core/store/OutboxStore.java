package org.enrollcheck.core.store;

import java.util.List;

/** Organizations' outboxes (FR-18, TI-05). */
public interface OutboxStore {

  /** @throws IllegalStateException when this action is already in the outbox (an action runs at most once) */
  void add(OutboxMessage message);

  /** The organization's outbox, newest first. */
  List<OutboxMessage> messages(OrgId orgId);
}
