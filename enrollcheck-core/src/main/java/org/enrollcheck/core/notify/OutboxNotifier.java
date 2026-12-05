package org.enrollcheck.core.notify;

import java.time.Clock;
import java.util.UUID;
import org.enrollcheck.core.store.OutboxMessage;
import org.enrollcheck.core.store.OutboxStore;

/**
 * DR-10 v1: a notice becomes a message in the organization's outbox, addressed to its recipients, and is never sent.
 * Its key fills the outbox's once-only column, so a repeated event adds nothing.
 */
public final class OutboxNotifier implements Notifier {

  /** The action type of outbox messages that are system notices, not approved actions. */
  public static final String TYPE_PREFIX = "notice:";

  private final OutboxStore outbox;
  private final Clock clock;

  public OutboxNotifier(OutboxStore outbox, Clock clock) {
    this.outbox = outbox;
    this.clock = clock;
  }

  @Override
  public void send(Notice n) {
    String body = "To: " + String.join(", ", n.to()) + "\nSubject: " + n.subject() + "\n\n" + n.body();
    try {
      outbox.add(new OutboxMessage(UUID.randomUUID(), n.orgId(), null, n.packetId(), n.key(), TYPE_PREFIX + n.kind(),
          "system", body, null, clock.instant()));
    } catch (IllegalStateException alreadyThere) {
      // The same event's notice is already in the outbox.
    }
  }
}
