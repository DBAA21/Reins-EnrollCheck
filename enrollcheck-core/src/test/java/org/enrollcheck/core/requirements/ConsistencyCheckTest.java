package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.ChecksPlugin.doc;
import static org.enrollcheck.core.testkit.ChecksPlugin.facts;

import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/** The consistency standard check across every document that carries the field. */
class ConsistencyCheckTest {

  private final ChecksPlugin plugin = new ChecksPlugin();

  private static Packet packet() {
    return ChecksPlugin.packet("p").document("d1", "form", "x").document("d2", "card", "y").build();
  }

  @Test
  void datesInDifferentFormatsAgree() {
    var r = plugin.run(facts(packet(),
        doc("d1", "form", "holderName", "Alex Sample", "birthDate", "2021-03-04"),
        doc("d2", "card", "holderName", "Alex Sample", "birthDate", "March 4, 2021")), "FC-CON:consistency");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void passesWhenNamesDifferOnlyInCaseAccentsAndSpacing() {
    var r = plugin.run(facts(packet(),
        doc("d1", "form", "holderName", "José  Sample", "birthDate", "3/4/2021"),
        doc("d2", "card", "holderName", "jose sample", "birthDate", "2021-03-04")), "FC-CON:consistency");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void failsWithOneInconsistentFindingPerField() {
    var r = plugin.run(facts(packet(),
        doc("d1", "form", "holderName", "Alex Sample", "birthDate", "2021-03-04"),
        doc("d2", "card", "holderName", "Alexis Sample", "birthDate", "2021-03-05")), "FC-CON:consistency");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).hasSize(2).allSatisfy(f -> assertThat(f.type()).isEqualTo(FindingType.INCONSISTENT));
    assertThat(r.findings().get(0).evidence())
        .containsExactly(Evidence.quote("d1", 1, "Alex Sample"), Evidence.quote("d2", 1, "Alexis Sample"));
  }

  @Test
  void anUnreadableDateIsANoteNotAMismatch() {
    var r = plugin.run(facts(packet(),
        doc("d1", "form", "holderName", "Alex Sample", "birthDate", "2021-03-04"),
        doc("d2", "card", "holderName", "Alex Sample", "birthDate", "04 Mar 2021")), "FC-CON:consistency");
    assertThat(r.findings()).isEmpty();
    assertThat(r.outcome()).isEqualTo(RuleOutcome.INDETERMINATE);
    assertThat(r.notes()).containsExactly("d2: field birthDate is not a readable date: 04 Mar 2021");
  }

  @Test
  void blankAndMissingValuesAreIgnored() {
    var r = plugin.run(facts(packet(),
        doc("d1", "form", "holderName", "Alex Sample", "birthDate", null),
        doc("d2", "card", "holderName", "Alex Sample")), "FC-CON:consistency");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.PASS);
  }
}
