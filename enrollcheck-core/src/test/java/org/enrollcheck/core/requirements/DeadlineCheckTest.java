package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.ChecksPlugin.doc;
import static org.enrollcheck.core.testkit.ChecksPlugin.facts;

import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/** The deadline standard check, in business days after an applicant attribute and in days after a field. */
class DeadlineCheckTest {

  private final ChecksPlugin plugin = new ChecksPlugin();

  /** Start Friday 2026-08-14: 3 business days later is Wednesday 2026-08-19. */
  private static Packet packet() {
    return ChecksPlugin.packet("p").attribute("startDate", "2026-08-14").document("d1", "form", "x").build();
  }

  private RuleResult businessDays(String filedDate) {
    return plugin.run(facts(packet(), doc("d1", "form", "filedDate", filedDate)), "FC-DL:deadline");
  }

  @Test
  void passesOnTheLastBusinessDay() {
    assertThat(businessDays("2026-08-19").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void failsWithLateTheDayAfter() {
    var r = businessDays("8/20/2026");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.LATE);
      assertThat(f.description()).contains("deadline 2026-08-19");
    });
  }

  @Test
  void weekendsDoNotCount() {
    assertThat(StandardChecks.plusBusinessDays(java.time.LocalDate.of(2026, 8, 14), 1,
        org.enrollcheck.core.spi.BusinessCalendar.usFederal())).isEqualTo(java.time.LocalDate.of(2026, 8, 17));
  }

  @Test
  void calendarDaysAfterAFieldOfTheSameDocument() {
    var pass = plugin.run(facts(packet(), doc("d1", "form", "issueDate", "2026-08-01", "filedDate", "2026-08-11")),
        "FC-DLF:deadline");
    var late = plugin.run(facts(packet(), doc("d1", "form", "issueDate", "2026-08-01", "filedDate", "2026-08-12")),
        "FC-DLF:deadline");
    assertThat(pass.outcome()).isEqualTo(RuleOutcome.PASS);
    assertThat(late.outcome()).isEqualTo(RuleOutcome.FAIL);
  }

  @Test
  void isIndeterminateWithoutTheBaseDate() {
    var noStart = ChecksPlugin.packet("p").document("d1", "form", "x").build();
    var r = plugin.run(facts(noStart, doc("d1", "form", "filedDate", "2026-08-20")), "FC-DL:deadline");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.INDETERMINATE);
    assertThat(r.notes()).containsExactly("d1: field startDate was not extracted");
  }
}
