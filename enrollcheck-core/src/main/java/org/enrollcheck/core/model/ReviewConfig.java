package org.enrollcheck.core.model;

/**
 * The three evaluation configurations (SPEC section 9). Recorded at SESSION_STARTED.
 *
 * <ul>
 *   <li>{@link #LLM_ONLY} (config 1): one Claude call sees the packet text and the requirement list;
 *       no tools, no rules, no retrieval, no verification (D10).
 *   <li>{@link #GROUNDED} (config 2): rules run in code, the Reviewer gets regulation search and the
 *       named graph queries as tools; no verification.
 *   <li>{@link #FULL} (config 3): as GROUNDED, plus the Judge and approval-gated actions.
 * </ul>
 */
public enum ReviewConfig {
  LLM_ONLY,
  GROUNDED,
  FULL;

  /** Configs 1 and 2 have no verification step, so their findings stay PROPOSED and no action is built. */
  public boolean verifies() {
    return this == FULL;
  }
}
