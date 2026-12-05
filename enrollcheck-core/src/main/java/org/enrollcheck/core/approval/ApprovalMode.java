package org.enrollcheck.core.approval;

/**
 * How a FULL session treats its proposed actions.
 *
 * <ul>
 *   <li>WAIT: the session waits for each decision through the attached ApprovalActor, then runs approved actions
 *       itself (the CLI and the eval).
 *   <li>HAND_OFF: the session stores one {@link PendingApproval} per action and completes; the durable ApprovalActor
 *       then owns each request: timers, the decision and the execution (the web app, DR-11).
 * </ul>
 */
public enum ApprovalMode {
  WAIT,
  HAND_OFF
}
