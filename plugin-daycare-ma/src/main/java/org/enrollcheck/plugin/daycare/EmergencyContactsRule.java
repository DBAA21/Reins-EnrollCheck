package org.enrollcheck.plugin.daycare;

import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.spi.CandidateFinding;
import org.enrollcheck.core.spi.PacketFacts;
import org.enrollcheck.core.spi.ReviewRule;

/**
 * DC-03: the face sheet lists at least {@link #MINIMUM} emergency contact with a name and a telephone
 * number. 606 CMR 7.04(7)(a)1.d asks for "the name, address and telephone number of the person to
 * contact in case of emergency"; it names one person and no larger count (D11). SPEC DC-03 checks the
 * name and phone; the address is an open owner question.
 */
final class EmergencyContactsRule implements ReviewRule {

  static final int MINIMUM = 1;
  static final int SLOTS = 2;
  static final String TYPE = "emergency-contacts";

  @Override
  public String ruleId() {
    return "DC-03:contact-count";
  }

  @Override
  public String requirementId() {
    return "DC-03";
  }

  @Override
  public List<CandidateFinding> evaluate(PacketFacts facts) {
    List<CandidateFinding> out = new ArrayList<>();
    for (Document d : facts.documentsOfType(TYPE)) {
      String id = d.documentId();
      boolean anyContactField = false;
      for (int i = 1; i <= SLOTS; i++) {
        anyContactField |= Fields.extracted(facts, id, "contact" + i + "Name")
            || Fields.extracted(facts, id, "contact" + i + "Phone");
      }
      if (!anyContactField) {
        continue;                                    // contacts not extracted: nothing to count
      }
      int complete = 0;
      for (int i = 1; i <= SLOTS; i++) {
        if (Fields.value(facts, id, "contact" + i + "Name").isPresent()
            && Fields.value(facts, id, "contact" + i + "Phone").isPresent()) {
          complete++;
        }
      }
      if (complete < MINIMUM) {
        out.add(new CandidateFinding(FindingType.MISSING,
            "Face sheet " + id + " lists no emergency contact with both a name and a telephone number",
            List.of(Fields.evidence(facts, id, "contact1Name"), Fields.evidence(facts, id, "contact1Phone"))));
      }
    }
    return out;
  }
}
