package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Origin;
import org.junit.jupiter.api.Test;

/** Demo polish round 2: the packet list's who-has-to-act count and the escalated approval copy. */
class DemoPolishRound2Test {

  private static Finding finding(String id, String requirementId, FindingType type, String summary,
      FindingStatus status, Evidence evidence) {
    return new Finding(id, requirementId, requirementId + ":check", type, Origin.RULE, summary, summary,
        List.of(evidence), List.of(), status, null);
  }

  private static Finding missing(String id, String requirementId, String summary) {
    return finding(id, requirementId, FindingType.MISSING, summary, FindingStatus.VERIFIED,
        Evidence.absence(List.of("d1")));
  }

  /**
   * Item 1: a checklist requirement and an organization's added requirement for the same document report it missing
   * twice; the applicant still has one document to provide (as the packet page and the document request count it).
   */
  @Test
  void theSameMissingDocumentFromTwoRequirementsCountsOnce() {
    var findings = List.of(
        missing("R-02:presence#1", "R-02", "Exam statement is missing."),
        missing("R-03:presence#1", "R-03", "Contact sheet is missing."),
        missing("ORG-1:presence#1", "ORG-1", "Contact sheet is missing"),
        finding("R-04:expiry#1", "R-04", FindingType.EXPIRED, "The upload is out of date.", FindingStatus.VERIFIED,
            Evidence.quote("d1", 1, "2020")),
        finding("R-05:signature#1", "R-05", FindingType.UNSIGNED, "The upload is not signed.",
            FindingStatus.VERIFIED, Evidence.field("d1", "signature", 1)),
        finding("R-06:presence#1", "R-06", FindingType.MISSING, "Intake form is missing.", FindingStatus.UNVERIFIED,
            Evidence.absence(List.of("d1"))),
        finding("R-07:presence#1", "R-07", FindingType.MISSING, "Other form is missing.", FindingStatus.REJECTED,
            Evidence.absence(List.of("d1"))));

    // Exam statement, contact sheet, and document d1 (expired and unsigned): three documents.
    assertThat(ApiViews.documentsNeeded(findings)).isEqualTo(3);
    assertThat(ApiViews.documentsNeeded(List.of())).isZero();
  }

  /** Item 1, the second checklist: two requirements about one missing form are one document. */
  @Test
  void twoRequirementsAboutOneMissingFormCountOnce() {
    var findings = List.of(missing("A-01:presence#1", "A-01", "Form X is missing."),
        missing("A-02:presence#1", "A-02", "Form X is missing."));
    assertThat(ApiViews.documentsNeeded(findings)).isEqualTo(1);
  }

  /**
   * Item 3: an escalated request carries both notes on one card; the staff note must not say a staff member approves
   * while the decision note says an admin decides.
   */
  @Test
  void theStaffNoteNamesNoRoleSoItHoldsForAnEscalatedRequest() {
    assertThat(ApiViews.ActionView.STAFF_NOTE).doesNotContainIgnoringCase("staff member")
        .contains("Nothing is saved to the outbox until it is approved");
    assertThat(ApiViews.ActionView.escalationNote(2)).endsWith("An admin needs to decide.");
  }
}
