package org.enrollcheck.core.testkit;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.approval.ApprovalStore;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.StoreUnavailableException;

/** An ApprovalStore whose calls the test can make fail or hold. A failed transition writes nothing. */
public final class ControllableApprovalStore implements ApprovalStore {

  private final ApprovalStore delegate;
  public final AtomicInteger failInserts = new AtomicInteger();
  public final AtomicInteger failTransitions = new AtomicInteger();
  public final AtomicInteger failUnfinished = new AtomicInteger();
  public final AtomicInteger unfinishedCalls = new AtomicInteger();
  /** When set, transitions wait for it before they go on (and then fail or not). */
  public volatile CountDownLatch holdTransitions;
  /** When set, unfinished() waits for it. */
  public volatile CountDownLatch holdUnfinished;
  public final AtomicInteger transitionsStarted = new AtomicInteger();

  public ControllableApprovalStore(ApprovalStore delegate) {
    this.delegate = delegate;
  }

  private static StoreUnavailableException down() {
    return new StoreUnavailableException("test: store down", null);
  }

  private static void await(CountDownLatch latch) {
    if (latch != null) {
      try {
        latch.await(10, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }

  @Override
  public void insert(List<PendingApproval> rows) {
    if (failInserts.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
      throw down();
    }
    delegate.insert(rows);
  }

  @Override
  public Optional<PendingApproval> find(OrgId orgId, String actionId) {
    return delegate.find(orgId, actionId);
  }

  @Override
  public List<PendingApproval> forPacket(OrgId orgId, String packetId) {
    return delegate.forPacket(orgId, packetId);
  }

  @Override
  public List<PendingApproval> forOrganization(OrgId orgId) {
    return delegate.forOrganization(orgId);
  }

  /** When set, the next failing transitions throw "outcome unknown" instead of a plain failure. */
  public volatile boolean outcomeUnknown;

  @Override
  public List<PendingApproval> unfinished() {
    unfinishedCalls.incrementAndGet();
    await(holdUnfinished);
    if (failUnfinished.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
      throw down();
    }
    return delegate.unfinished();
  }

  @Override
  public Optional<PendingApproval> transition(PendingApproval expected, PendingApproval next, AuditEntry event) {
    transitionsStarted.incrementAndGet();
    await(holdTransitions);
    if (failTransitions.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
      if (outcomeUnknown) {
        throw new OutcomeUnknownException("test: connection lost at commit", null);
      }
      throw down();
    }
    return delegate.transition(expected, next, event);
  }
}
