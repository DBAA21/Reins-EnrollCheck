package org.enrollcheck.plugin.onboarding;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.enrollcheck.api.CandidateFinding;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.ReviewRule;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.FindingType;

/**
 * OB-05: the PFML notice comes back either signed by the employee or with a record that the employee declined.
 * DFML: "The notice must include the opportunity for an employee to accept or decline receipt of the information.
 * Each employee should return a signed form, or the employer needs to be able to show their effort to give the
 * information to the employee." A decline needs no signature; an acceptance does. Nothing extracted: nothing to say.
 */
final class PfmlAcknowledgmentRule implements ReviewRule {

  private static final Pattern DECLINE = Pattern.compile("\\bdeclin(e|ed|es|ing)\\b");
  private static final Pattern NEGATION = Pattern.compile("\\b(not|never|no)\\b|n't\\b");

  /** "I decline to acknowledge receipt" is a decline; "I have not declined" is not. */
  static boolean isDecline(String acknowledgment) {
    String v = acknowledgment.toLowerCase(Locale.ROOT);
    return DECLINE.matcher(v).find() && !NEGATION.matcher(v).find();
  }

  static final String TYPE = "pfml-acknowledgment";

  @Override
  public String ruleId() {
    return "OB-05:signed-or-declined";
  }

  @Override
  public String requirementId() {
    return "OB-05";
  }

  @Override
  public List<CandidateFinding> evaluate(PacketFacts facts) {
    List<CandidateFinding> out = new ArrayList<>();
    for (Document d : facts.documentsOfType(TYPE)) {
      String id = d.documentId();
      if (!Fields.extracted(facts, id, "acknowledgment") && !Fields.extracted(facts, id, "employeeSignature")) {
        continue;
      }
      boolean declined = Fields.value(facts, id, "acknowledgment").map(PfmlAcknowledgmentRule::isDecline).orElse(false);
      if (declined || Fields.value(facts, id, "employeeSignature").isPresent()) {
        continue;
      }
      out.add(new CandidateFinding(FindingType.UNSIGNED,
          "PFML notice acknowledgment is not signed, and it does not record that the employee declined.",
          "Document " + id + " has no employeeSignature and its acknowledgment is not a decline",
          List.of(Fields.evidence(facts, id, "employeeSignature"))));
    }
    return out;
  }
}
