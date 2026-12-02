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
  SESSION_COMPLETED
}
