package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.ManualTime;
import com.typesafe.config.ConfigFactory;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.approval.ApprovalStore;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.report.ApprovalAudit;
import org.enrollcheck.core.store.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * A waiting request revised or withdrawn behind the durable ApprovalActor's back, as the web does after a dismissal:
 * the actor's next write loses the version check, it re-reads the row and acts on what it says now. A revised request
 * runs its revised draft; a withdrawn one never reminds, escalates, runs or takes a decision; a decided one can't be
 * revised.
 */
class DurableApprovalRevisionTest {

  private static final ActorTestKit testKit =
      ActorTestKit.create(ManualTime.config().withFallback(ConfigFactory.load()));
  private static final ManualTime time = ManualTime.get(testKit.system());

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  private final DurableFixture f = new DurableFixture();

  private akka.actor.typed.ActorRef<ApprovalActor.Command> start() {
    var actor = testKit.spawn(ApprovalActor.durable(f.deps()));
    f.sync(testKit, actor);
    return actor;
  }

  private void pass(Duration d) {
    f.clock.advance(d);
    time.timePasses(d);
  }

  private ApprovalStore.AuditEntry event(PendingApproval r, EventType type) {
    return new ApprovalStore.AuditEntry("web", type, Map.of("actionId", r.actionId(), "user", "dana"),
        f.clock.instant());
  }

  /** What the web writes when one of two issues is dismissed. */
  private PendingApproval revise(PendingApproval current, String draft) {
    return f.rows.transition(current, current.revised(current.action().revised(List.of("f1"), draft)),
        event(current, EventType.APPROVAL_REVISED)).orElseThrow();
  }

  @Test
  void aRevisedRequestRunsItsRevisedDraft() {
    PendingApproval r = f.open("- one\n- two");
    var actor = start();
    revise(r, "- one");

    var reply = f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF);
    assertThat(reply).isInstanceOfSatisfying(ApprovalActor.Accepted.class,
        a -> assertThat(a.row().action().draft()).isEqualTo("- one"));
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.data.messages(f.org)).singleElement().satisfies(m -> assertThat(m.body()).isEqualTo("- one"));
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isEqualTo(1);
    assertThat(f.count(r, EventType.APPROVAL_REVISED)).isEqualTo(1);
    assertThat(ApprovalAudit.violations(f.events(r))).isEmpty();
  }

  /** Known limit (DECISIONS): an edit typed on the old text is saved exactly as typed. */
  @Test
  void anEditedDraftAfterARevisionIsSavedVerbatim() {
    PendingApproval r = f.open("- one\n- two");
    var actor = start();
    revise(r, "- one");
    String typed = "Hello,\n\n- one\n- two\n";
    assertThat(f.decide(testKit, actor, r, Decision.approvedWithEdit("dana", typed).byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.data.messages(f.org)).singleElement().satisfies(m -> assertThat(m.body()).isEqualTo(typed));
  }

  @Test
  void aWithdrawnRequestNeverRemindsEscalatesRunsOrTakesADecision() {
    PendingApproval r = f.open();
    var actor = start();
    f.rows.transition(r, r.withdrawn("every issue it asked about was dismissed"),
        event(r, EventType.APPROVAL_WITHDRAWN)).orElseThrow();

    // Well past every reminder and the escalation.
    for (int i = 0; i < 4; i++) {
      pass(Duration.ofSeconds(10));
      f.sync(testKit, actor);
    }
    assertThat(f.count(r, EventType.REMINDER)).isZero();
    assertThat(f.count(r, EventType.ESCALATED)).isZero();
    assertThat(f.row(r).state()).isEqualTo(PendingApproval.State.WITHDRAWN);

    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.ORG_ADMIN))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.ALREADY_DECIDED));
    f.sync(testKit, actor);
    assertThat(f.count(r, EventType.APPROVAL_DECIDED)).isZero();
    assertThat(f.executor.calls).hasValue(0);
    assertThat(f.data.messages(f.org)).isEmpty();
    assertThat(f.listener.count("reminded")).isZero();
    assertThat(f.listener.count("escalated")).isZero();
  }

  @Test
  void aDecidedRequestCanNotBeRevised() {
    PendingApproval r = f.open("- one\n- two");
    var actor = start();
    assertThat(f.decide(testKit, actor, r, Decision.approved("dana").byUser("u-1"), Role.STAFF))
        .isInstanceOf(ApprovalActor.Accepted.class);
    // The revision was built from the row as it was before the decision: the version check refuses it.
    assertThat(f.rows.transition(r, r.revised(r.action().revised(List.of("f1"), "- one")),
        event(r, EventType.APPROVAL_REVISED))).isEmpty();
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.data.messages(f.org)).singleElement()
        .satisfies(m -> assertThat(m.body()).isEqualTo("- one\n- two"));
    assertThat(f.count(r, EventType.APPROVAL_REVISED)).isZero();
  }

  @Test
  void anEscalatedRevisedRequestStillNeedsAnOrgAdminAndRunsTheRevisedDraft() {
    PendingApproval r = f.open("- one\n- two");
    var actor = start();
    for (int i = 0; i < 3; i++) {
      pass(Duration.ofSeconds(10));
      int n = i + 1;
      DurableFixture.eventually(() -> f.count(r, EventType.REMINDER) + f.count(r, EventType.ESCALATED) == n);
      f.sync(testKit, actor);
    }
    PendingApproval escalated = f.row(r);
    assertThat(escalated.state()).isEqualTo(PendingApproval.State.ESCALATED);
    PendingApproval revised = revise(escalated, "- one");
    assertThat(revised.state()).isEqualTo(PendingApproval.State.ESCALATED);
    assertThat(revised.reminders()).isEqualTo(escalated.reminders());

    assertThat(f.decide(testKit, actor, r, Decision.approved("sam").byUser("u-2"), Role.STAFF))
        .isEqualTo(new ApprovalActor.Refused(ApprovalActor.Refusal.NEEDS_ORG_ADMIN));
    assertThat(f.decide(testKit, actor, r, Decision.approved("ada").byUser("u-1"), Role.ORG_ADMIN))
        .isInstanceOf(ApprovalActor.Accepted.class);
    DurableFixture.eventually(() -> f.row(r).state() == PendingApproval.State.EXECUTED);
    assertThat(f.data.messages(f.org)).singleElement().satisfies(m -> assertThat(m.body()).isEqualTo("- one"));
  }
}
