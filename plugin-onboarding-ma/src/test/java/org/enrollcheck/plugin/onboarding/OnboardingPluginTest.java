package org.enrollcheck.plugin.onboarding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.util.List;
import org.enrollcheck.api.ApplicantField;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.testkit.Outcome;
import org.enrollcheck.testkit.PluginTestKit;
import org.enrollcheck.testkit.RuleCheck;
import org.junit.jupiter.api.Test;

/** onboarding-ma is discoverable and consistent, and its checks behave at their deadlines (SPEC section 6). */
class OnboardingPluginTest {

  private final OnboardingPlugin plugin = new OnboardingPlugin();

  private RuleCheck check(Facts facts, String ruleId) {
    return PluginTestKit.runRules(plugin, facts.build()).stream().filter(r -> r.ruleId().equals(ruleId))
        .findFirst().orElseThrow();
  }

  @Test
  void isDiscoveredAndConsistent() {
    var found = PluginTestKit.discover(OnboardingPlugin.ID).orElseThrow();
    var set = found.requirements();
    assertThat(set.displayName()).isEqualTo("Employee onboarding (Massachusetts)");
    assertThat(set.requirements()).extracting(r -> r.id())
        .containsExactly("OB-01", "OB-02", "OB-03", "OB-04", "OB-05", "OB-06", "OB-07");
    assertThat(set.applicantFields()).extracting(f -> f.id(), f -> f.type()).containsExactly(
        tuple("employeeName", ApplicantField.Type.TEXT), tuple("dateOfBirth", ApplicantField.Type.DATE),
        tuple("startDate", ApplicantField.Type.DATE), tuple("email", ApplicantField.Type.EMAIL));
    assertThat(found.rules()).extracting(r -> r.ruleId()).containsExactly("OB-05:signed-or-declined");
    assertThat(set.sensitivity("dateOfBirth")).contains(org.enrollcheck.api.SensitiveKind.DOB);
    assertThat(found.actionsRequiringApproval()).singleElement().satisfies(a -> {
      assertThat(a.id()).isEqualTo("document_request");
      assertThat(a.draftTemplate()).contains("{{findings}}").doesNotContain("{{packetId}}");
    });
  }

  /** Demo polish P1: the email to the employee holds no staff-only note; staff see that note outside the email. */
  @Test
  void theDocumentRequestHasNoStaffOnlyNote() {
    assertThat(plugin.actionsRequiringApproval()).singleElement()
        .satisfies(a -> assertThat(a.draftTemplate()).doesNotContain("staff review").doesNotContain("(This is a draft")
            .endsWith("Human resources\n"));
  }

  /** Every citation names a passage of the corpus: no requirement rests on text that isn't there. */
  @Test
  void everyCitationResolvesToACorpusPassage() {
    for (var r : plugin.requirements().requirements()) {
      assertThat(r.citations()).as(r.id()).isNotEmpty()
          .allSatisfy(c -> assertThat(plugin.corpus().passage(c)).as(r.id() + " cites " + c).isPresent());
    }
  }

  @Test
  void aMissingI9FailsBothSectionsAndSkipsTheirOtherChecks() {
    var results = PluginTestKit.runRules(plugin, Facts.packet().doc("d2", "form-w4", "employeeSignature", "Sam Lee").build());
    assertThat(results).filteredOn(r -> r.requirementId().equals("OB-01") || r.requirementId().equals("OB-02"))
        .extracting(RuleCheck::ruleId, RuleCheck::outcome).containsExactly(
            tuple("OB-01:presence", Outcome.FAIL), tuple("OB-01:signature", Outcome.SKIPPED),
            tuple("OB-01:deadline", Outcome.SKIPPED), tuple("OB-02:presence", Outcome.FAIL),
            tuple("OB-02:signature", Outcome.SKIPPED), tuple("OB-02:deadline", Outcome.SKIPPED));
    var missing = results.stream().filter(r -> r.ruleId().equals("OB-01:presence")).findFirst().orElseThrow()
        .findings().get(0);
    assertThat(missing.type()).isEqualTo(FindingType.MISSING);
    assertThat(missing.citations()).extracting(c -> c.section())
        .contains("Form I-9 Instructions: Employees complete Section 1 by the first day of employment");
  }

  @Test
  void section1IsDueOnTheFirstDayOfWork() {
    assertThat(check(Facts.packet().doc("d1", "form-i9", "section1Date", Facts.START), "OB-01:deadline").outcome())
        .isEqualTo(Outcome.PASS);
    var late = check(Facts.packet().doc("d1", "form-i9", "section1Date", "2026-09-15"), "OB-01:deadline");
    assertThat(late.outcome()).isEqualTo(Outcome.FAIL);
    assertThat(late.findings()).singleElement().satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.LATE));
  }

  /** "If an employee begins employment on Monday, you must ... complete Section 2 on or before the Thursday." */
  @Test
  void section2IsDueOnTheThirdBusinessDay() {
    assertThat(check(Facts.packet().doc("d1", "form-i9", "section2Date", "2026-09-17"), "OB-02:deadline").outcome())
        .isEqualTo(Outcome.PASS);
    assertThat(check(Facts.packet().doc("d1", "form-i9", "section2Date", "2026-09-18"), "OB-02:deadline").outcome())
        .isEqualTo(Outcome.FAIL);
    // Started on a Thursday: Friday, Monday, Tuesday.
    var thursday = Facts.packet().startDate("2026-09-17");
    assertThat(check(thursday.doc("d1", "form-i9", "section2Date", "2026-09-22"), "OB-02:deadline").outcome())
        .isEqualTo(Outcome.PASS);
    assertThat(check(Facts.packet().startDate("2026-09-17").doc("d1", "form-i9", "section2Date", "2026-09-23"),
        "OB-02:deadline").outcome()).isEqualTo(Outcome.FAIL);
  }

  @Test
  void unsignedSectionsAreReported() {
    var i9 = Facts.packet().doc("d1", "form-i9", "employeeSignature", null, "employerSignature", "Pat Boss");
    assertThat(check(i9, "OB-01:signature").findings()).singleElement()
        .satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.UNSIGNED));
    assertThat(check(i9, "OB-02:signature").outcome()).isEqualTo(Outcome.PASS);
  }

  @Test
  void w4AndM4NeedToBeThereAndSigned() {
    var signed = Facts.packet().doc("d2", "form-w4", "employeeSignature", "Sam Lee")
        .doc("d3", "form-m4", "employeeSignature", null);
    assertThat(check(signed, "OB-03:signature").outcome()).isEqualTo(Outcome.PASS);
    assertThat(check(signed, "OB-04:signature").findings()).singleElement()
        .satisfies(f -> assertThat(f.summary()).isEqualTo("Form M-4 is not signed."));
    assertThat(check(Facts.packet(), "OB-04:presence").outcome()).isEqualTo(Outcome.FAIL);
  }

  @Test
  void thePfmlNoticeIsDueWithin30DaysAndTheNewHireReportWithin14() {
    assertThat(check(Facts.packet().doc("d4", "pfml-acknowledgment", "noticeDate", "2026-10-14"), "OB-05:deadline")
        .outcome()).isEqualTo(Outcome.PASS);
    assertThat(check(Facts.packet().doc("d4", "pfml-acknowledgment", "noticeDate", "2026-10-15"), "OB-05:deadline")
        .outcome()).isEqualTo(Outcome.FAIL);
    assertThat(check(Facts.packet().doc("d5", "new-hire-report", "filingDate", "2026-09-28"), "OB-06:deadline")
        .outcome()).isEqualTo(Outcome.PASS);
    assertThat(check(Facts.packet().doc("d5", "new-hire-report", "filingDate", "2026-09-29"), "OB-06:deadline")
        .findings()).singleElement().satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.LATE));
  }

  @Test
  void aNameThatDiffersAcrossFormsIsInconsistent() {
    var facts = Facts.packet()
        .doc("d1", "form-i9", "employeeName", "Samira Lee", "dateOfBirth", "1994-03-02")
        .doc("d2", "form-w4", "employeeName", "Samira Leigh");
    assertThat(check(facts, "OB-07:consistency").findings()).singleElement()
        .satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.INCONSISTENT));
    var same = Facts.packet()
        .doc("d1", "form-i9", "employeeName", "Samira Lee", "dateOfBirth", "1994-03-02")
        .doc("d2", "form-w4", "employeeName", "Samira Lee");
    assertThat(check(same, "OB-07:consistency").outcome()).isEqualTo(Outcome.PASS);
  }

  @Test
  void corpusHasEveryPassageOnce() {
    var labels = plugin.corpus().passages().stream().map(p -> p.section()).toList();
    assertThat(labels).hasSize(26).doesNotHaveDuplicates();
    assertThat(plugin.corpus().passages()).allSatisfy(p -> assertThat(p.text()).isNotBlank());
    assertThat(List.copyOf(OnboardingPlugin.CORPUS_FILES)).hasSize(6);
  }

  /** The excerpts are the documents' own text: no browser print header or page number made it in. */
  @Test
  void noPrintHeaderIsInAnyPassage() {
    var header = java.util.regex.Pattern.compile("Mass\\.gov|\\d{1,2}:\\d{2}\\s*[AP]M|Page \\d+ of \\d+|https?://");
    assertThat(plugin.corpus().passages()).allSatisfy(p ->
        assertThat(header.matcher(p.text()).find()).as(p.section()).isFalse());
  }
}
