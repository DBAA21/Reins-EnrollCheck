package org.enrollcheck.core.model;

/**
 * Lifecycle of a finding: PROPOSED, then VERIFIED or REJECTED by the Judge. A finding still
 * rejected after the revision cap becomes UNVERIFIED and goes to the human (SPEC section 2).
 */
public enum FindingStatus {
  PROPOSED,
  VERIFIED,
  REJECTED,
  UNVERIFIED
}
