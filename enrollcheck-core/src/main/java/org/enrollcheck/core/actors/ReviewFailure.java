package org.enrollcheck.core.actors;

import org.enrollcheck.core.model.Usage;

/** Why a Reviewer request failed, with the spend so far. Sent back inside a StatusReply error. */
public final class ReviewFailure extends RuntimeException {

  private static final long serialVersionUID = 1L;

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
  private final String detail;
  private final transient ReviewerActor.Proposals partial;

  public ReviewFailure(Kind kind, String message, Usage usage) {
    this(kind, message, usage, null);
  }

  private ReviewFailure(Kind kind, String message, Usage usage, ReviewerActor.Proposals partial) {
    super(kind + ": " + message);
    this.kind = kind;
    this.usage = usage;
    this.detail = message;
    this.partial = partial;
  }

  /** The same failure, carrying what the Reviewer's check_requirement calls found before it (FR-11, FR-23). */
  ReviewFailure withPartial(ReviewerActor.Proposals checks) {
    return new ReviewFailure(kind, detail, usage, checks);
  }

  public Kind kind() {
    return kind;
  }

  public Usage usage() {
    return usage;
  }

  /** The rule findings and checked requirements of a failed proposal, or null. */
  public ReviewerActor.Proposals partial() {
    return partial;
  }
}
