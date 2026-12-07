package org.enrollcheck.core.store;

import java.time.Clock;
import java.util.UUID;
import org.enrollcheck.core.action.ActionExecutor;
import org.enrollcheck.core.model.Action;

/** FR-18 for the web app: an approved action goes into its organization's outbox store. Nothing is sent. */
public final class OutboxStoreExecutor implements ActionExecutor {

  private final OutboxStore outbox;
  private final Clock clock;

  public OutboxStoreExecutor(OutboxStore outbox, Clock clock) {
    this.outbox = outbox;
    this.clock = clock;
  }

  @Override
  public String execute(OrgId orgId, String sessionId, String packetId, Action action) {
    var message = new OutboxMessage(UUID.randomUUID(), orgId, sessionId, packetId, action.actionId(),
        action.actionType(), action.recipientRole(), action.draft(), action.decidedBy(), clock.instant());
    outbox.add(message);
    return message.reference();
  }

  /** The action's entry already in this organization's outbox: a re-run answers it instead of adding another. */
  @Override
  public java.util.Optional<String> existing(OrgId orgId, String actionId) {
    return outbox.find(orgId, actionId).map(OutboxMessage::reference);
  }
}
