package org.enrollcheck.testkit;

import java.util.List;

/** One rule's result on one packet: its outcome, the findings it produced and any notes. */
public record RuleCheck(String ruleId, String requirementId, Outcome outcome, List<FoundIssue> findings,
    List<String> notes) {

  public RuleCheck {
    findings = List.copyOf(findings);
    notes = List.copyOf(notes);
  }
}
