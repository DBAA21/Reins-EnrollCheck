package org.enrollcheck.web;

import java.time.Instant;

/**
 * A person's later mark on a finding of a finished review, kept beside packet.json and logged in the audit log:
 * DISMISSED (UI-07, "this finding is wrong", with a reason) or REVIEWED (FR-28: a finding without a valid citation
 * that a person checked). D16 (b): a review mark never lets a finding into a document request.
 */
public record Annotation(Kind kind, String findingId, String user, Instant at, String reason) {

  public enum Kind {
    DISMISSED,
    REVIEWED
  }
}
