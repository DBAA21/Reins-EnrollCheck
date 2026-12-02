package org.enrollcheck.core.spi;

import java.util.List;

/**
 * A deterministic Java check behind one requirement, for logic the standard checks can't express.
 * It must not call an LLM or do I/O. The core adds the requirement's citations to its findings.
 */
public interface ReviewRule {
  String ruleId();

  String requirementId();

  /** An empty list means the packet passes this rule. */
  List<CandidateFinding> evaluate(PacketFacts facts);
}
