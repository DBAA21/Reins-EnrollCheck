package org.enrollcheck.core.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.junit.jupiter.api.Test;

/** DS-03, TI-01, TI-05: packet data in memory is scoped by organization; the audit log is append-only. */
class InMemoryPacketDataTest {

  private static final Instant T = Instant.parse("2026-12-03T12:00:00Z");

  private static PacketRow packet(OrgId org, UUID id, String status, Instant at) {
    return new PacketRow(org, id, "library-card", status, at, "{}");
  }

  @Test
  void packetsReviewsAndMarksAreScopedByOrganization() {
    var data = new InMemoryPacketData();
    var a = OrgId.random();
    var b = OrgId.random();
    var p = UUID.randomUUID();
    data.save(packet(a, p, "DONE", T));
    data.save(packet(a, UUID.randomUUID(), "REVIEWING", T.plusSeconds(1)));
    data.save(packet(b, UUID.randomUUID(), "DONE", T));

    assertThat(data.find(a, p)).isPresent();
    assertThat(data.find(b, p)).as("another organization's packet").isEmpty();
    assertThat(data.packets(a)).hasSize(2).first().satisfies(r -> assertThat(r.status()).isEqualTo("REVIEWING"));
    assertThat(data.withStatus(List.of("REVIEWING"))).hasSize(1);

    data.addMark(a, p, new ReviewStore.Mark("DISMISSED", "f1", "dana", T, "wrong"));
    assertThat(data.marks(a, p)).hasSize(1);
    assertThat(data.marks(b, p)).isEmpty();
  }

  /** A merged issue row is dismissed as one: its marks are added all or none. */
  @Test
  void severalMarksAreAddedAllOrNone() {
    var data = new InMemoryPacketData();
    var a = OrgId.random();
    var p = UUID.randomUUID();
    data.addMark(a, p, new ReviewStore.Mark("DISMISSED", "f2", "dana", T, "wrong"));

    assertThatThrownBy(() -> data.addMarks(a, p, List.of(new ReviewStore.Mark("DISMISSED", "f1", "sam", T, "x"),
        new ReviewStore.Mark("DISMISSED", "f2", "sam", T, "x")))).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> data.addMarks(a, p, List.of(new ReviewStore.Mark("DISMISSED", "f3", "sam", T, "x"),
        new ReviewStore.Mark("DISMISSED", "f3", "sam", T, "x")))).isInstanceOf(IllegalStateException.class);
    assertThat(data.marks(a, p)).extracting(ReviewStore.Mark::findingId).containsExactly("f2");

    data.addMarks(a, p, List.of(new ReviewStore.Mark("DISMISSED", "f1", "sam", T, "x"),
        new ReviewStore.Mark("DISMISSED", "f3", "sam", T, "x"), new ReviewStore.Mark("REVIEWED", "f2", "sam", T, null)));
    assertThat(data.marks(a, p)).extracting(ReviewStore.Mark::findingId).containsExactly("f2", "f1", "f3", "f2");
    assertThat(data.marks(OrgId.random(), p)).isEmpty();
  }

  @Test
  void theAuditLogIsAppendOnlyAndBelongsToOneOrganization() {
    var data = new InMemoryPacketData();
    var a = OrgId.random();
    data.append(a, new TrajectoryEvent("s-1", 1, T, "session", EventType.SESSION_STARTED, Map.of(), null, null, null));
    data.append(a, new TrajectoryEvent("s-1", 2, T, "session", EventType.SESSION_COMPLETED, Map.of(), null, null, null));
    var mark = data.appendNext(a, "s-1", "web", EventType.FINDING_DISMISSED, Map.of("user", "dana"), T);
    assertThat(mark.seq()).isEqualTo(3);
    assertThat(data.events(a, "s-1")).extracting(TrajectoryEvent::seq).containsExactly(1L, 2L, 3L);
    assertThat(data.events(OrgId.random(), "s-1")).as("another organization sees nothing").isEmpty();
    assertThatThrownBy(() -> data.append(a,
        new TrajectoryEvent("s-1", 2, T, "x", EventType.ERROR, Map.of(), null, null, null)))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> data.append(OrgId.random(),
        new TrajectoryEvent("s-1", 9, T, "x", EventType.ERROR, Map.of(), null, null, null)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theOutboxIsPerOrganizationAndAnActionRunsOnce() {
    var data = new InMemoryPacketData();
    var a = OrgId.random();
    var executor = new OutboxStoreExecutor(data, java.time.Clock.fixed(T, java.time.ZoneOffset.UTC));
    var action = new org.enrollcheck.core.model.Action(UUID.randomUUID().toString(), "reminder_email", "applicant",
        "Hello", List.of("f1"), org.enrollcheck.core.model.ActionStatus.APPROVED, "dana");
    String ref = executor.execute(a, "s-1", "p-1", action);
    assertThat(ref).startsWith("outbox:");
    assertThat(data.messages(a)).singleElement().satisfies(m -> {
      assertThat(m.body()).isEqualTo("Hello");
      assertThat(m.approvedBy()).isEqualTo("dana");
    });
    assertThat(data.messages(OrgId.random())).isEmpty();
    assertThatThrownBy(() -> executor.execute(a, "s-1", "p-1", action)).isInstanceOf(IllegalStateException.class);
  }
}
