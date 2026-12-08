package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.ManualTime;
import com.typesafe.config.ConfigFactory;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** DR-16: forgetting an organization cancels its approval timers; the other organization's keep running. */
class DurableForgetOrganizationTest {

  private static final ActorTestKit testKit =
      ActorTestKit.create(ManualTime.config().withFallback(ConfigFactory.load()));
  private static final ManualTime time = ManualTime.get(testKit.system());

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  private final DurableFixture f = new DurableFixture();

  private void pass(Duration d) {
    f.clock.advance(d);
    time.timePasses(d);
  }

  /** A stored OPEN request of another organization. */
  private PendingApproval openOf(OrgId org) {
    String sessionId = UUID.randomUUID().toString();
    Action a = new Action(UUID.randomUUID().toString(), DurableFixture.TYPE, "holder", "Hi", List.of("f1"),
        ActionStatus.PROPOSED, null);
    PendingApproval row = PendingApproval.open(org, sessionId, "p-2", DurableFixture.PLUGIN, a, f.clock.instant(),
        DurableFixture.TIMING);
    f.data.appendNext(org, sessionId, "approval", EventType.APPROVAL_REQUESTED, Map.of("actionId", a.actionId()),
        f.clock.instant());
    f.store.insert(List.of(row));
    return row;
  }

  @Test
  void theForgottenOrganizationsTimersStopAndItsRequestsCantBeDecided() {
    PendingApproval mine = f.open();
    PendingApproval other = openOf(OrgId.random());
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);

    var done = testKit.<akka.Done>createTestProbe();
    actor.tell(new ApprovalActor.ForgetOrganization(f.org, done.getRef()));
    done.receiveMessage(Duration.ofSeconds(5));

    pass(Duration.ofSeconds(10));
    DurableFixture.eventually(() -> f.count(other, EventType.REMINDER) == 1);
    pass(Duration.ofSeconds(30));
    DurableFixture.eventually(() -> f.count(other, EventType.ESCALATED) == 1);
    assertThat(f.count(mine, EventType.REMINDER)).as("no reminder for the forgotten organization").isZero();
    assertThat(f.count(mine, EventType.ESCALATED)).isZero();

    assertThat(f.decide(testKit, actor, mine, Decision.approved("dana"), Role.ORG_ADMIN))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.NOT_FOUND));
    actor.tell(new ApprovalActor.Open(f.org, List.of(mine.actionId())));
    pass(Duration.ofMinutes(1));
    assertThat(f.count(mine, EventType.REMINDER)).isZero();
    assertThat(f.row(mine).state()).isEqualTo(PendingApproval.State.OPEN);
  }
}
