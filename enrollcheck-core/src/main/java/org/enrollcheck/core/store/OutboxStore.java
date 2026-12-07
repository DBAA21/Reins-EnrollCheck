package org.enrollcheck.core.store;

import java.util.List;
import java.util.Optional;

/** Organizations' outboxes (FR-18, TI-05). */
public interface OutboxStore {

  /** @throws IllegalStateException when this action is already in the outbox (an action runs at most once) */
  void add(OutboxMessage message);

  /** This organization's outbox entry for the action, if it has one (TI-05: never another organization's). */
  Optional<OutboxMessage> find(OrgId orgId, String actionId);

  /** The organization's outbox, newest first. */
  List<OutboxMessage> messages(OrgId orgId);
}
