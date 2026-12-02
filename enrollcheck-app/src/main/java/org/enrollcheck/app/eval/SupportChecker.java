package org.enrollcheck.app.eval;

import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.verify.CitationCheck;

/**
 * SPEC section 9: a claim is supported when every citation resolves and, unless it is MISSING, its
 * evidence is in the packet. This is the same rule as the Judge's code pre-check ({@link
 * CitationCheck}, FR-12), so config 3 and the metric agree by construction. Whether the passage really
 * backs the finding is the separate hand-check of 30 findings per configuration.
 */
public final class SupportChecker {

  private final EnrollCheckPlugin plugin;

  public SupportChecker(EnrollCheckPlugin plugin) {
    this.plugin = plugin;
  }

  public boolean supported(Finding f, Packet packet) {
    return CitationCheck.problems(f, packet, plugin).isEmpty();
  }

  static String normalize(String s) {
    return CitationCheck.normalize(s);
  }
}
