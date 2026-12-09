package org.enrollcheck.core.model;

/** Kinds of trajectory event (FR-20). */
public enum EventType {
  SESSION_STARTED,
  PACKET_LOADED,
  /** The packet, its documents and SUBJECT_TO edges were written to the knowledge graph (KR-06). */
  GRAPH_LOADED,
  RETRIEVAL,
  LLM_REQUEST,
  LLM_RESPONSE,
  TOOL_CALL,
  RULE_RESULT,
  FINDING_PROPOSED,
  VERDICT,
  ACTION_PROPOSED,
  APPROVAL_REQUESTED,
  APPROVAL_DECIDED,
  /** A pending approval is still waiting; a reminder went out (FR-17). */
  REMINDER,
  /** Nobody decided after the reminders; the action is escalated and never runs (FR-17). */
  ESCALATED,
  ACTION_EXECUTED,
  ERROR,
  BUDGET_EXCEEDED,
  SESSION_COMPLETED,
  /** After the review: a person dismissed a finding as wrong, with a reason (UI-07). */
  FINDING_DISMISSED,
  /** After the review: a person marked a finding without a valid citation as reviewed (FR-28). */
  FINDING_REVIEWED,
  /** A person revealed a masked value (FR-30). */
  VALUE_REVEALED,
  /**
   * After a dismissal: a document request still waiting for a decision now asks only about its remaining issues,
   * with its draft rebuilt. Not a decision.
   */
  APPROVAL_REVISED,
  /** After a dismissal: every issue a waiting document request asked about was dismissed, so it is withdrawn. */
  APPROVAL_WITHDRAWN
}
