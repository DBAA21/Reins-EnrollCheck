package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.POLICY;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.add;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.changes;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.tighten;

import java.util.List;
import java.util.Map;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/** KL-04, KL-05: how an organization's changes are applied to a plugin's requirements. */
class RequirementMergeTest {

  private final RequirementSet set = new ChecksPlugin().requirements();

  @Test
  void withoutChangesTheSetIsTheSameInstance() {
    var merged = RequirementMerge.apply(set, OrgRequirements.NONE);
    assertThat(merged.set()).isSameAs(set);
    assertThat(merged.applied()).isEmpty();
  }

  @Test
  void aTightenedCheckGetsTheStricterValueAndItsDescriptionSaysSo() {
    var merged = RequirementMerge.apply(set, changes(ChecksPlugin.ID, tighten("FC-EXP", "expiry", "issueDate",
        "months", 6)));
    var r = merged.set().requirement("FC-EXP").orElseThrow();
    assertThat(r.checks().get(0).params()).containsEntry("validFor", 6L).containsEntry("unit", "months")
        .containsEntry("field", "issueDate");
    assertThat(r.description()).isEqualTo("Request form issued within the last 12 months. Your organization's "
        + "policy is stricter: valid for 6 months (checklist: 12 months).");
    assertThat(r.citations()).containsExactly("check-rules#rule-2");
    assertThat(merged.extraCitations("FC-EXP", 0)).containsExactly(POLICY);
    assertThat(merged.extraCitations("FC-EXP", 1)).isEmpty();
    // Every other requirement is untouched, in order.
    assertThat(merged.set().requirements()).extracting(x -> x.id())
        .containsExactlyElementsOf(set.requirements().stream().map(x -> x.id()).toList());
    assertThat(merged.set().requirement("FC-DL")).containsSame(set.requirement("FC-DL").orElseThrow());
  }

  @Test
  void aValueNoLongerStricterThanANewPluginReleaseIsIgnored() {
    var stricterPlugin = withExpiry(4);
    var merged = RequirementMerge.apply(stricterPlugin, changes(ChecksPlugin.ID,
        tighten("FC-EXP", "expiry", "issueDate", "months", 6)));
    assertThat(merged.set().requirement("FC-EXP").orElseThrow().checks().get(0).params())
        .containsEntry("validFor", 4);
    assertThat(merged.applied()).isEmpty();
    assertThat(Tightening.effective(stricterPlugin, tighten("FC-EXP", "expiry", "issueDate", "months", 6))).isFalse();
    assertThat(Tightening.effective(set, tighten("FC-EXP", "expiry", "issueDate", "months", 6))).isTrue();
  }

  @Test
  void aStaleChangeIsSkipped() {
    var otherUnit = tighten("FC-EXP", "expiry", "issueDate", "days", 30);
    var otherField = tighten("FC-EXP", "expiry", "filedDate", "months", 6);
    var gone = tighten("FC-GONE", "expiry", "issueDate", "months", 6);
    var merged = RequirementMerge.apply(set, changes(ChecksPlugin.ID, otherUnit, otherField, gone));
    assertThat(merged.set().requirements()).containsExactlyElementsOf(set.requirements());
    assertThat(merged.applied()).isEmpty();
  }

  @Test
  void anAddedRequirementIsPresenceOfItsTypeCitingThePolicy() {
    var merged = RequirementMerge.apply(set, changes(ChecksPlugin.ID, add(2, "waiver"), add(1, "card")));
    assertThat(merged.set().requirements()).hasSize(set.requirements().size() + 2);
    var org1 = merged.set().requirements().get(set.requirements().size());
    assertThat(org1.id()).isEqualTo("ORG-1");
    assertThat(org1.documentType()).isEqualTo("card");
    assertThat(org1.appliesWhen()).isEqualTo(new AppliesWhen.Always());
    assertThat(org1.checks()).containsExactly(new CheckSpec("presence", Map.of()));
    assertThat(org1.citations()).containsExactly(POLICY);
    assertThat(merged.set().requirements().get(set.requirements().size() + 1).id()).isEqualTo("ORG-2");
    assertThat(merged.extraCitations("ORG-1", 0)).isEmpty();
  }

  @Test
  void yearsBecomeMonthsWhenTightened() {
    var years = OrgRequirementFixtures.years();
    var merged = RequirementMerge.apply(years, changes("fake-years", tighten("FY-01", "expiry", "issueDate", "years",
        18)));
    var r = merged.set().requirement("FY-01").orElseThrow();
    assertThat(r.checks().get(1).params()).containsEntry("validFor", 18L).containsEntry("unit", "months");
    assertThat(r.description()).endsWith("valid for 18 months (checklist: 24 months).");
    assertThat(merged.applied()).hasSize(1);
  }

  @Test
  void aDeadlineSaysWithin() {
    var merged = RequirementMerge.apply(set, changes(ChecksPlugin.ID,
        tighten("FC-DL", "deadline", "filedDate", "businessDays", 1)));
    var r = merged.set().requirement("FC-DL").orElseThrow();
    assertThat(r.checks().get(0).params()).containsEntry("within", 1L).containsEntry("after", "startDate");
    assertThat(r.description()).endsWith("stricter: within 1 business day (checklist: 3 business days).");
  }

  private RequirementSet withExpiry(int months) {
    var reqs = set.requirements().stream().map(r -> !r.id().equals("FC-EXP") ? r
        : new org.enrollcheck.api.Requirement(r.id(), r.description(), r.documentType(), r.appliesWhen(),
            List.of(new CheckSpec("expiry", Map.of("field", "issueDate", "validFor", months, "unit", "months"))),
            r.citations())).toList();
    return new RequirementSet(set.pluginId(), set.displayName(), set.applicantFields(), set.documentTypes(), reqs,
        set.sensitiveFields(), set.applicantRole());
  }
}
