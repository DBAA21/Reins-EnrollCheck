package org.enrollcheck.core.actors;

import org.enrollcheck.core.model.Usage;

/** Why a Reviewer request failed, with the spend so far. Sent back inside a StatusReply error. */
public final class ReviewFailure extends RuntimeException {

  public enum Kind {
    /** The model's output stayed invalid after one corrective retry (FR-09). */
    INVALID_OUTPUT,
    /** A per-session cap was reached (NFR-06). */
    BUDGET_EXCEEDED,
    /** The LLM call failed after the client's retries (NFR-04). */
    LLM_FAILED,
    /** A request arrived while another was in progress. */
    BUSY
  }

  private final Kind kind;
  private final Usage usage;

  public ReviewFailure(Kind kind, String message, Usage usage) {
    super(kind + ": " + message);
    this.kind = kind;
    this.usage = usage;
  }

  public Kind kind() {
    return kind;
  }

  public Usage usage() {
    return usage;
  }
}
