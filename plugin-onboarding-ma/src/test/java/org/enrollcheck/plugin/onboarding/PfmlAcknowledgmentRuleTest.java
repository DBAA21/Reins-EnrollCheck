package org.enrollcheck.plugin.onboarding;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.api.model.FindingType;
import org.junit.jupiter.api.Test;

/** OB-05: signed, or a recorded decline; a passing and a failing case (CLAUDE.md). */
class PfmlAcknowledgmentRuleTest {

  private final PfmlAcknowledgmentRule rule = new PfmlAcknowledgmentRule();

  @Test
  void aSignedAcknowledgmentPasses() {
    var facts = Facts.packet().doc("d4", "pfml-acknowledgment", "acknowledgment", "I accept receipt",
        "employeeSignature", "Samira Lee").build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }

  @Test
  void aRecordedDeclinePassesWithoutASignature() {
    var facts = Facts.packet().doc("d4", "pfml-acknowledgment", "acknowledgment", "Employee declined to acknowledge",
        "employeeSignature", null).build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }

  @Test
  void anAcceptanceWithoutASignatureIsUnsigned() {
    var facts = Facts.packet().doc("d4", "pfml-acknowledgment", "acknowledgment", "I accept receipt",
        "employeeSignature", null).build();
    assertThat(rule.evaluate(facts)).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.UNSIGNED);
      assertThat(f.summary()).contains("not signed").contains("declined");
    });
  }

  /** A negated decline is not a decline: without a signature it is unsigned. */
  @Test
  void aNegatedDeclineStillNeedsASignature() {
    for (String text : new String[] {"I have not declined", "Employee did not decline", "I don't decline"}) {
      var facts = Facts.packet().doc("d4", "pfml-acknowledgment", "acknowledgment", text,
          "employeeSignature", null).build();
      assertThat(rule.evaluate(facts)).as(text).singleElement()
          .satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.UNSIGNED));
    }
    assertThat(PfmlAcknowledgmentRule.isDecline("Declined to acknowledge receipt")).isTrue();
  }

  @Test
  void fieldsNotExtractedGiveNoFinding() {
    assertThat(rule.evaluate(Facts.packet().unextracted("d4", "pfml-acknowledgment").build())).isEmpty();
  }
}
