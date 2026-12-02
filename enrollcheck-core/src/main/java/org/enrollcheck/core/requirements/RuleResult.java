package org.enrollcheck.core.requirements;

import java.util.List;
import org.enrollcheck.core.model.Finding;

/** One rule's outcome and the cited findings it produced. */
public record RuleResult(String ruleId, String requirementId, RuleOutcome outcome, List<Finding> findings) {
  public RuleResult {
    findings = List.copyOf(findings);
  }
}
