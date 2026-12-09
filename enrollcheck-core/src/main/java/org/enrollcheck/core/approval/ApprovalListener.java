package org.enrollcheck.core.approval;

/**
 * Told by the durable ApprovalActor after each stored change of a request, so a front end can notify people (the
 * web app sends escalation notices through its Notifier). Calls come from the actor: they must not block, and any
 * exception is logged and ignored. They must be idempotent: after a restart the actor tells {@link #escalated} again
 * for every request still ESCALATED, so a notice lost in the restart is sent (keyed, e.g. {@code
 * escalation:<actionId>}).
 */
public interface ApprovalListener {

  ApprovalListener NONE = new ApprovalListener() {};

  default void opened(PendingApproval row) {}

  default void reminded(PendingApproval row) {}

  default void escalated(PendingApproval row) {}

  default void decided(PendingApproval row) {}

  default void executed(PendingApproval row) {}

  default void failed(PendingApproval row) {}

  /** A waiting request now asks about fewer issues (a person dismissed one); told by the writer of that change. */
  default void revised(PendingApproval row) {}

  /** A waiting request was withdrawn (every issue it asked about was dismissed); told by the writer of that change. */
  default void withdrawn(PendingApproval row) {}
}
