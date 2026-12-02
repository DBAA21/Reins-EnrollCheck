package org.enrollcheck.plugin.daycare;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.FindingType;
import org.junit.jupiter.api.Test;

/** DC-01 content rule: dose dates on a record; signer and signature on an exemption. */
class ImmunizationRecordRuleTest {

  private final ImmunizationRecordRule rule = new ImmunizationRecordRule();

  @Test
  void passesForARecordWithDates() {
    var facts = Facts.packet().doc("d2", "immunization-record", "doseDates", "DTaP 2023-07-20").build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }

  @Test
  void failsWithMissingForARecordWithoutDates() {
    var facts = Facts.packet().doc("d2", "immunization-record", "doseDates", null).build();
    assertThat(rule.evaluate(facts)).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.evidence()).containsExactly(Evidence.field("d2", "doseDates", null));
    });
  }

  @Test
  void passesForAReligiousExemptionSignedByAParent() {
    var facts = Facts.packet().doc("d5", "immunization-exemption", "exemptionType", "Religious",
        "signerRole", "Parent", "signerSignature", "Casey Sample").build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }

  @Test
  void passesForAMedicalExemptionSignedByAPhysicianAssistant() {
    var facts = Facts.packet().doc("d5", "immunization-exemption", "exemptionType", "medical",
        "signerRole", "physician assistant", "signerSignature", "Sam Example").build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }

  @Test
  void failsWithUnsignedForAnUnsignedExemption() {
    var facts = Facts.packet().doc("d5", "immunization-exemption", "exemptionType", "religious",
        "signerRole", "parent", "signerSignature", null).build();
    assertThat(rule.evaluate(facts)).singleElement()
        .satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.UNSIGNED));
  }

  @Test
  void failsWhenAMedicalExemptionIsSignedByAParent() {
    var facts = Facts.packet().doc("d5", "immunization-exemption", "exemptionType", "medical",
        "signerRole", "parent", "signerSignature", "Casey Sample").build();
    assertThat(rule.evaluate(facts)).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.UNSIGNED);
      assertThat(f.description()).contains("signed by a parent").contains("physician");
    });
  }

  @Test
  void reportsNothingForFieldsThatWereNotExtracted() {
    var facts = Facts.packet().unextracted("d2", "immunization-record").unextracted("d5", "immunization-exemption")
        .build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }
}
