package org.enrollcheck.core.approval;

import java.time.Duration;
import java.util.Objects;

/**
 * FR-17: while an approval is pending, a reminder goes out every {@code remindEvery}; after {@code
 * maxReminders} reminders, the request escalates {@code escalateAfter} later. Escalation never approves.
 */
public record ApprovalTiming(Duration remindEvery, int maxReminders, Duration escalateAfter) {

  public ApprovalTiming {
    Objects.requireNonNull(remindEvery, "remindEvery");
    Objects.requireNonNull(escalateAfter, "escalateAfter");
    if (remindEvery.isNegative() || remindEvery.isZero() || escalateAfter.isNegative() || maxReminders < 0) {
      throw new IllegalArgumentException("invalid approval timing: " + remindEvery + ", " + maxReminders + ", "
          + escalateAfter);
    }
  }

  /** The reference.conf defaults: remind every 5 minutes, twice, then escalate 5 minutes later. */
  public static final ApprovalTiming DEFAULT = new ApprovalTiming(Duration.ofMinutes(5), 2, Duration.ofMinutes(5));

  /** When the request escalates if nobody answers. */
  public Duration escalatesAfter() {
    return remindEvery.multipliedBy(maxReminders).plus(escalateAfter);
  }
}
