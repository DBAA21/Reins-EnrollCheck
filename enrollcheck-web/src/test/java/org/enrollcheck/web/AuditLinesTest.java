package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.junit.jupiter.api.Test;

/**
 * Demo polish P6: a RULE_RESULT is one check of a requirement, so a requirement whose first check passed and whose
 * other checks could not decide reads as three distinct lines, not "met" next to "could not be checked".
 */
class AuditLinesTest {

  private static String line(String ruleId, String outcome, List<String> findingIds) {
    return AuditLines.summary(new TrajectoryEvent("s", 1, Instant.EPOCH, "rules", EventType.RULE_RESULT,
        Map.of("ruleId", ruleId, "requirementId", "R-1", "outcome", outcome, "findingIds", findingIds), null, null,
        null));
  }

  @Test
  void eachRuleResultNamesItsCheck() {
    assertThat(line("R-1:presence", "PASS", List.of())).isEqualTo("Requirement R-1, on-file check: passed");
    assertThat(line("R-1:signature", "INDETERMINATE", List.of()))
        .isEqualTo("Requirement R-1, signature check: could not be checked");
    assertThat(line("R-1:expiry", "FAIL", List.of("R-1:expiry#1"))).isEqualTo("Requirement R-1, expiry check: 1 issue found");
    assertThat(line("R-1:signature", "SKIPPED", List.of()))
        .isEqualTo("Requirement R-1, signature check: skipped, the document is missing");
    assertThat(line("R-1:content-rule", "PASS", List.of())).isEqualTo("Requirement R-1, content rule check: passed");
    assertThat(line("R-1:applies-when", "NOT_APPLICABLE", List.of())).isEqualTo("Requirement R-1: does not apply");
  }

  @Test
  void checksOfOneRequirementGiveDistinctLines() {
    var lines = List.of(line("R-1:presence", "PASS", List.of()), line("R-1:signature", "INDETERMINATE", List.of()),
        line("R-1:expiry", "INDETERMINATE", List.of()));
    assertThat(lines).doesNotHaveDuplicates();
  }

  private static TrajectoryEvent event(EventType type, Map<String, Object> payload) {
    return new TrajectoryEvent("s", 1, Instant.EPOCH, "web", type, payload, null, null, null);
  }

  @Test
  void aRevisedRequestNamesTheIssuesItNoLongerAsksAboutAndThePerson() {
    var one = event(EventType.APPROVAL_REVISED, Map.of("actionId", "a-1", "user", "dana",
        "removedFindingIds", List.of("R-1:presence#1"), "findingIds", List.of("R-2:presence#1")));
    assertThat(AuditLines.summary(one))
        .isEqualTo("Document request updated: it no longer asks about issue R-1:presence#1");
    assertThat(AuditLines.user(one)).isEqualTo("dana");
    var two = event(EventType.APPROVAL_REVISED, Map.of("user", "dana", "removedFindingIds", List.of("a", "b")));
    assertThat(AuditLines.summary(two)).isEqualTo("Document request updated: it no longer asks about issues a, b");
  }

  @Test
  void aWithdrawnRequestSaysNothingWasSavedAndNamesThePerson() {
    var e = event(EventType.APPROVAL_WITHDRAWN, Map.of("actionId", "a-1", "user", "dana",
        "removedFindingIds", List.of("a"), "reason", "every issue it asked about was dismissed"));
    assertThat(AuditLines.summary(e)).isEqualTo(
        "Document request withdrawn: every issue it asked about was dismissed. Nothing was saved to the outbox");
    assertThat(AuditLines.user(e)).isEqualTo("dana");
    assertThat(AuditLines.user(event(EventType.APPROVAL_WITHDRAWN, Map.of()))).isNull();
  }

  @Test
  void aMergedRowDismissedAsOneNamesEachIssueOnceAndAnOlderEventStillReads() {
    var merged = event(EventType.FINDING_DISMISSED, Map.of("findingId", "a", "findingIds", List.of("a", "b"),
        "user", "dana", "reason", "both are in the folder"));
    assertThat(AuditLines.summary(merged)).isEqualTo("dana dismissed issues a, b: both are in the folder");
    assertThat(AuditLines.user(merged)).isEqualTo("dana");
    var one = event(EventType.FINDING_DISMISSED, Map.of("findingId", "a", "findingIds", List.of("a"),
        "user", "dana", "reason", "on file"));
    assertThat(AuditLines.summary(one)).isEqualTo("dana dismissed issue a: on file");
    var older = event(EventType.FINDING_DISMISSED, Map.of("findingId", "a", "user", "dana", "reason", "on file"));
    assertThat(AuditLines.summary(older)).isEqualTo("dana dismissed issue a: on file");
  }
}
