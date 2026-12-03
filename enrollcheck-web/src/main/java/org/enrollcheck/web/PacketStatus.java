package org.enrollcheck.web;

/** SPEC section 2: Uploaded → Reviewing → Needs approval → Done, or Failed. */
public enum PacketStatus {
  UPLOADED,
  REVIEWING,
  NEEDS_APPROVAL,
  DONE,
  FAILED
}
