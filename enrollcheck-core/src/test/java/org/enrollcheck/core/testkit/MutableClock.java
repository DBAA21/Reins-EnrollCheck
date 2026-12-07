package org.enrollcheck.core.testkit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A clock the test moves (with ManualTime, move both). {@link #crashNext()} makes the next read throw once: a way to
 * make an actor fail inside its own message handling.
 */
public final class MutableClock extends Clock {

  private final AtomicReference<Instant> now;
  private final AtomicBoolean crash = new AtomicBoolean();

  public MutableClock(Instant start) {
    this.now = new AtomicReference<>(start);
  }

  public void advance(Duration d) {
    now.updateAndGet(t -> t.plus(d));
  }

  public void crashNext() {
    crash.set(true);
  }

  /** The time, without tripping {@link #crashNext()}: for the test's own reads. */
  public Instant peek() {
    return now.get();
  }

  @Override
  public Instant instant() {
    if (crash.compareAndSet(true, false)) {
      throw new IllegalStateException("test: clock crash");
    }
    return now.get();
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return this;
  }
}
