package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.ChecksPlugin.doc;
import static org.enrollcheck.core.testkit.ChecksPlugin.facts;

import java.time.LocalDate;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/** The expiry standard check (12 months), judged against the packet's asOfDate 2026-09-01 (FR-03). */
class ExpiryCheckTest {

  private final ChecksPlugin plugin = new ChecksPlugin();

  private static Packet packet() {
    return ChecksPlugin.packet("p").document("d1", "form", "Issued 2025-08-15").build();
  }

  private RuleResult run(String issueDate) {
    return plugin.run(facts(packet(), doc("d1", "form", "issueDate", issueDate)), "FC-EXP:expiry");
  }

  @Test
  void passesWithinTheValidityPeriod() {
    assertThat(run("2025-09-15").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void stillValidOnTheLastDay() {
    assertThat(run("2025-09-01").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void failsWithExpiredAfterTheValidityPeriod() {
    var r = run("August 15, 2025");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.EXPIRED);
      assertThat(f.description()).contains("2025-08-15").contains("valid until 2026-08-15");
      assertThat(f.evidence()).containsExactly(Evidence.quote("d1", 1, "August 15, 2025"));
    });
  }

  @Test
  void usesTheAsOfDateNotTheClock() {
    var later = ChecksPlugin.packet("p").asOf(LocalDate.of(2027, 1, 1)).document("d1", "form", "x").build();
    var r = plugin.run(facts(later, doc("d1", "form", "issueDate", "2025-12-15")), "FC-EXP:expiry");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(run("2025-12-15").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void isIndeterminateForABlankOrUnreadableDate() {
    assertThat(run(null).outcome()).isEqualTo(RuleOutcome.INDETERMINATE);
    var r = run("sometime last spring");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.INDETERMINATE);
    assertThat(r.notes()).containsExactly("d1: field issueDate is not a readable date: sometime last spring");
  }
}
