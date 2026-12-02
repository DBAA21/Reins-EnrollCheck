package org.enrollcheck.core.requirements;

import java.util.List;
import org.enrollcheck.core.model.Finding;

/**
 * One rule's outcome and the cited findings it produced. {@code notes} explain an INDETERMINATE
 * outcome (or a partial one, such as one of two documents being unreadable).
 */
public record RuleResult(String ruleId, String requirementId, RuleOutcome outcome, List<Finding> findings, List<String> notes) {
  public RuleResult {
    findings = List.copyOf(findings);
    notes = List.copyOf(notes);
  }

  public RuleResult(String ruleId, String requirementId, RuleOutcome outcome, List<Finding> findings) {
    this(ruleId, requirementId, outcome, findings, List.of());
  }
}
