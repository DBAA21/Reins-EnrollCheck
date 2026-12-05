package org.enrollcheck.core.notify;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.List;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.Test;

/** DR-10 v1: a notice is stored in its organization's outbox, addressed, never sent, and only once per event. */
class OutboxNotifierTest {

  @Test
  void aNoticeLandsInItsOrganizationsOutboxOnce() {
    var outbox = new InMemoryPacketData();
    var notifier = new OutboxNotifier(outbox, Clock.systemUTC());
    OrgId a = OrgId.random();
    var notice = new Notice(a, "escalation:x1", "escalation", List.of("admin@a.example"), "Subject", "Body", "p1");

    notifier.send(notice);
    notifier.send(notice);

    assertThat(outbox.messages(a)).singleElement().satisfies(m -> {
      assertThat(m.actionType()).isEqualTo("notice:escalation");
      assertThat(m.actionId()).isEqualTo("escalation:x1");
      assertThat(m.body()).startsWith("To: admin@a.example\nSubject: Subject\n\nBody");
      assertThat(m.approvedBy()).isNull();
    });
    assertThat(outbox.messages(OrgId.random())).isEmpty();
  }
}
