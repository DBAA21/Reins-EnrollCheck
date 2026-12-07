package org.enrollcheck.core.actors;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.enrollcheck.core.action.ActionExecutor;
import org.enrollcheck.core.approval.ApprovalListener;
import org.enrollcheck.core.approval.ApprovalMode;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.approval.InMemoryApprovalStore;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OutboxStoreExecutor;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.testkit.ControllableApprovalStore;
import org.enrollcheck.core.testkit.MutableClock;

/** Stores, clock, executor and listener for the durable ApprovalActor's tests (hand-off mode, DR-11). */
final class DurableFixture {

  static final ApprovalTiming TIMING = new ApprovalTiming(Duration.ofSeconds(10), 2, Duration.ofSeconds(10));
  static final String PLUGIN = "fake";
  static final String TYPE = "reminder_email";

  final OrgId org = OrgId.random();
  final InMemoryPacketData data = new InMemoryPacketData();
  final InMemoryApprovalStore rows = new InMemoryApprovalStore(data);
  final ControllableApprovalStore store = new ControllableApprovalStore(rows);
  final MutableClock clock = new MutableClock(Instant.parse("2026-12-05T10:00:00Z"));
  final CountingExecutor executor = new CountingExecutor(new OutboxStoreExecutor(data, clock));
  final RecordingListener listener = new RecordingListener();
  volatile Set<String> listed = Set.of(TYPE);
  Duration retryDelay = Duration.ofMillis(200);
  Duration executionTimeout = Duration.ofSeconds(5);
  int maxAttempts = 3;

  ApprovalDeps deps() {
    return new ApprovalDeps(ApprovalMode.HAND_OFF, store, data, executor, listener, pluginId -> listed, clock, TIMING,
        retryDelay, executionTimeout, maxAttempts);
  }

  /** A stored OPEN request of a new session, as the session would write it, with its APPROVAL_REQUESTED event. */
  PendingApproval open(String draft) {
    String sessionId = UUID.randomUUID().toString();
    Action a = new Action(UUID.randomUUID().toString(), TYPE, "holder", draft, List.of("f1"), ActionStatus.PROPOSED,
        null);
    PendingApproval row = PendingApproval.open(org, sessionId, "p-1", PLUGIN, a, clock.instant(), TIMING);
    data.appendNext(org, sessionId, "approval", EventType.APPROVAL_REQUESTED, Map.of("actionId", a.actionId()),
        clock.instant());
    store.insert(List.of(row));
    return row;
  }

  PendingApproval open() {
    return open("Hello");
  }

  /** Crash point: an APPROVED row, with (or without) its APPROVAL_DECIDED event in the audit log. */
  PendingApproval approved(boolean logged) {
    PendingApproval row = open();
    PendingApproval approved = row.decided(Decision.approved("dana").byUser("u-1"), clock.instant());
    if (logged) {
      data.appendNext(org, row.sessionId(), "approval", EventType.APPROVAL_DECIDED, Map.of("actionId", row.actionId(),
          "outcome", "APPROVED", "decidedBy", "dana", "decidedById", "u-1"), clock.instant());
    }
    rows.put(approved);
    return approved;
  }

  PendingApproval row(PendingApproval r) {
    return rows.find(r.orgId(), r.actionId()).orElseThrow();
  }

  List<TrajectoryEvent> events(PendingApproval r) {
    return data.events(r.orgId(), r.sessionId());
  }

  long count(PendingApproval r, EventType type) {
    return events(r).stream().filter(e -> e.eventType() == type).count();
  }

  ApprovalActor.DecideReply decide(ActorTestKit kit, ActorRef<ApprovalActor.Command> actor, PendingApproval r,
      Decision d, Role role) {
    TestProbe<ApprovalActor.DecideReply> reply = kit.createTestProbe();
    actor.tell(new ApprovalActor.Decide(r.orgId(), r.actionId(), d, role, clock.peek().plusSeconds(60),
        reply.getRef()));
    return reply.receiveMessage(Duration.ofSeconds(5));
  }

  /**
   * Waits until the actor has handled everything sent before: a Decide on an unknown request is answered NOT_FOUND
   * only after the actor is running and has processed its earlier messages.
   */
  void sync(ActorTestKit kit, ActorRef<ApprovalActor.Command> actor) {
    TestProbe<ApprovalActor.DecideReply> reply = kit.createTestProbe();
    actor.tell(new ApprovalActor.Decide(org, "unknown-" + UUID.randomUUID(), Decision.approved("x"), Role.STAFF,
        clock.peek().plusSeconds(3600), reply.getRef()));
    var r = reply.receiveMessage(Duration.ofSeconds(5));
    if (!(r instanceof ApprovalActor.Refused f) || f.reason() != ApprovalActor.Refusal.NOT_FOUND) {
      throw new AssertionError("sync got " + r);
    }
  }

  static void eventually(BooleanSupplier condition) {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > until) {
        throw new AssertionError("condition not met within 5s");
      }
      try {
        Thread.sleep(10);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError(e);
      }
    }
  }

  /** Counts calls; can fail the next calls, or hold a given call until released. */
  static final class CountingExecutor implements ActionExecutor {
    final ActionExecutor delegate;
    final AtomicInteger calls = new AtomicInteger();
    final AtomicInteger failNext = new AtomicInteger();
    /** Calls (1-based) held until their latch is released; those in {@code failingHolds} then throw. */
    final java.util.Map<Integer, CountDownLatch> holds = new java.util.concurrent.ConcurrentHashMap<>();
    final Set<Integer> failingHolds = java.util.concurrent.ConcurrentHashMap.newKeySet();

    CountingExecutor(ActionExecutor delegate) {
      this.delegate = delegate;
    }

    @Override
    public String execute(OrgId orgId, String sessionId, String packetId, Action action) throws java.io.IOException {
      int n = calls.incrementAndGet();
      CountDownLatch hold = holds.get(n);
      if (hold != null) {
        try {
          hold.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        if (failingHolds.contains(n)) {
          throw new java.io.IOException("test: held call failed");
        }
      }
      if (failNext.getAndUpdate(k -> Math.max(0, k - 1)) > 0) {
        throw new java.io.IOException("test: disk full");
      }
      return delegate.execute(orgId, sessionId, packetId, action);
    }

    @Override
    public java.util.Optional<String> existing(OrgId orgId, String actionId) {
      return delegate.existing(orgId, actionId);
    }
  }

  static final class RecordingListener implements ApprovalListener {
    final List<String> calls = new CopyOnWriteArrayList<>();

    @Override
    public void opened(PendingApproval row) {
      calls.add("opened " + row.actionId());
    }

    @Override
    public void reminded(PendingApproval row) {
      calls.add("reminded " + row.actionId() + " " + row.reminders());
    }

    @Override
    public void escalated(PendingApproval row) {
      calls.add("escalated " + row.actionId());
    }

    @Override
    public void decided(PendingApproval row) {
      calls.add("decided " + row.actionId() + " " + row.state());
    }

    @Override
    public void executed(PendingApproval row) {
      calls.add("executed " + row.actionId());
    }

    @Override
    public void failed(PendingApproval row) {
      calls.add("failed " + row.actionId());
    }

    long count(String prefix) {
      return calls.stream().filter(c -> c.startsWith(prefix)).count();
    }
  }
}
