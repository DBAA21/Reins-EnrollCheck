package org.enrollcheck.core.model;

/**
 * Lifecycle of an outbound action (SPEC section 2): PROPOSED, PENDING_APPROVAL, APPROVED, EXECUTED,
 * or REJECTED, or ESCALATED after timeouts. A timeout or error never leads to APPROVED.
 */
public enum ActionStatus {
  PROPOSED,
  PENDING_APPROVAL,
  APPROVED,
  EXECUTED,
  REJECTED,
  ESCALATED
}
