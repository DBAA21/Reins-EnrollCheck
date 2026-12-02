package org.enrollcheck.core.model;

/** Kinds of issue a finding can report (SPEC section 2; LATE per D9). */
public enum FindingType {
  MISSING,
  EXPIRED,
  UNSIGNED,
  INCONSISTENT,
  LATE
}
