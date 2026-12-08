package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/** KL-05: only a limit can be made stricter, only to a lower whole number, never looser. */
class TighteningTest {

  private final RequirementSet set = new ChecksPlugin().requirements();

  @Test
  void aShorterValidityIsAccepted() {
    var outcome = Tightening.check(set, "FC-EXP", 0, 6);
    assertThat(outcome).isInstanceOf(Tightening.Outcome.Stricter.class);
    var limit = ((Tightening.Outcome.Stricter) outcome).limit();
    assertThat(limit).isEqualTo(new Tightening.Limit(0, "expiry", "issueDate", "months", "months", 12));
    assertThat(limit.maximum()).isEqualTo(11);
  }

  @Test
  void aLongerValidityIsRefusedWithThePlainMessage() {
    assertThat(Tightening.check(set, "FC-EXP", 0, 18)).isEqualTo(new Tightening.Outcome.Refused(
        "Enter a number lower than 12. Organizations can only make requirements stricter."));
  }

  @Test
  void theSameValueIsNotStricter() {
    assertThat(Tightening.check(set, "FC-EXP", 0, 12)).isEqualTo(new Tightening.Outcome.Refused(
        "Enter a number lower than 12. Organizations can only make requirements stricter."));
  }

  @Test
  void zeroOrLessIsOutOfRange() {
    assertThat(Tightening.check(set, "FC-EXP", 0, 0))
        .isEqualTo(new Tightening.Outcome.Refused("Enter a whole number from 1 to 11."));
    assertThat(Tightening.check(set, "FC-DL", 0, -1))
        .isEqualTo(new Tightening.Outcome.Refused("Enter a whole number from 1 to 2."));
  }

  @Test
  void aBusinessDayDeadlineCanBeShortened() {
    var outcome = Tightening.check(set, "FC-DL", 0, 2);
    assertThat(outcome).isInstanceOf(Tightening.Outcome.Stricter.class);
    assertThat(((Tightening.Outcome.Stricter) outcome).limit().unit()).isEqualTo("businessDays");
  }

  @Test
  void aDeadlineOfOneHasNothingStricter() {
    var oneDay = new RequirementSet("x", List.of(), List.of(new Requirement("R", "d", "form", new AppliesWhen.Always(),
        List.of(new CheckSpec("deadline", Map.of("field", "f", "within", 1, "unit", "days", "after", "s"))),
        List.of())));
    assertThat(Tightening.check(oneDay, "R", 0, 0)).isInstanceOf(Tightening.Outcome.NoLimit.class);
    assertThat(Tightening.limitOf(oneDay.requirements().get(0), 0)).isEmpty();
  }

  @Test
  void yearsAreCountedInMonths() {
    var years = OrgRequirementFixtures.years();
    var limit = Tightening.limitOf(years.requirements().get(0), 1).orElseThrow();
    assertThat(limit).isEqualTo(new Tightening.Limit(1, "expiry", "issueDate", "years", "months", 24));
    assertThat(Tightening.check(years, "FY-01", 1, 18)).isInstanceOf(Tightening.Outcome.Stricter.class);
    assertThat(Tightening.check(years, "FY-01", 1, 24)).isInstanceOf(Tightening.Outcome.Refused.class);
  }

  @Test
  void otherChecksHaveNoLimit() {
    assertThat(Tightening.check(set, "FC-SIG", 0, 1)).isInstanceOf(Tightening.Outcome.NoLimit.class); // presence
    assertThat(Tightening.check(set, "FC-SIG", 1, 1)).isInstanceOf(Tightening.Outcome.NoLimit.class); // signature
    assertThat(Tightening.check(set, "FC-CON", 0, 1)).isInstanceOf(Tightening.Outcome.NoLimit.class);
    assertThat(Tightening.check(set, "FC-EXP", 5, 1)).isInstanceOf(Tightening.Outcome.NoLimit.class);
    assertThat(Tightening.check(set, "NOPE", 0, 1)).isInstanceOf(Tightening.Outcome.NoLimit.class);
    assertThat(Tightening.check(set, "ORG-1", 0, 1)).isInstanceOf(Tightening.Outcome.NoLimit.class);
  }

  @Test
  void twoChecksOfTheSameKindAndFieldOfferNoLimit() {
    var twice = new Requirement("R", "d", "form", new AppliesWhen.Always(), List.of(
        new CheckSpec("expiry", Map.of("field", "issueDate", "validFor", 12, "unit", "months")),
        new CheckSpec("expiry", Map.of("field", "issueDate", "validFor", 24, "unit", "months"))), List.of());
    assertThat(Tightening.limitOf(twice, 0)).isEmpty();
    assertThat(Tightening.limitOf(twice, 1)).isEmpty();
  }
}
