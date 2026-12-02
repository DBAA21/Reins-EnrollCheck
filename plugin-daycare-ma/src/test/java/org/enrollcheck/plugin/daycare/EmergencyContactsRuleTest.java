package org.enrollcheck.plugin.daycare;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.core.model.FindingType;
import org.junit.jupiter.api.Test;

/** DC-03 contact count: at least one contact with a name and a phone (606 CMR 7.04(7)(a)1.d). */
class EmergencyContactsRuleTest {

  private final EmergencyContactsRule rule = new EmergencyContactsRule();

  @Test
  void passesWithOneCompleteContactInTheSecondSlot() {
    var facts = Facts.packet().doc("d1", "emergency-contacts", "contact1Name", "Morgan Lee", "contact1Phone", null,
        "contact2Name", "Taylor Brooks", "contact2Phone", "(555) 010-0190").build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }

  @Test
  void failsWithMissingWhenNoContactHasNameAndPhone() {
    var facts = Facts.packet().doc("d1", "emergency-contacts", "contact1Name", "Morgan Lee", "contact1Phone", " ",
        "contact2Name", null, "contact2Phone", "(555) 010-0190").build();
    assertThat(rule.evaluate(facts)).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.description()).contains("no emergency contact");
    });
  }

  @Test
  void reportsNothingWhenNoContactFieldWasExtracted() {
    // An extraction that recorded the document but none of its contact fields says nothing about contacts.
    var facts = Facts.packet().doc("d1", "emergency-contacts", "childName", "Jordan Avery Sample").build();
    assertThat(rule.evaluate(facts)).isEmpty();
  }

  @Test
  void reportsNothingWhenTheFaceSheetWasNotExtracted() {
    assertThat(rule.evaluate(Facts.packet().unextracted("d1", "emergency-contacts").build())).isEmpty();
  }
}
