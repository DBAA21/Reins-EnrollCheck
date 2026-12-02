package org.enrollcheck.plugin.daycare;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.spi.CandidateFinding;
import org.enrollcheck.core.spi.PacketFacts;
import org.enrollcheck.core.spi.ReviewRule;

/**
 * DC-01, beyond the standard presence, signature and expiry checks (D11 depth: presence, provider
 * signature and dates):
 *
 * <ul>
 *   <li>An immunization record must list the immunization dates (606 CMR 7.04(7)(a)13.a: immunized
 *       "in accordance with the current Department of Public Health's recommended schedules").
 *       Blank dates are MISSING.
 *   <li>An exemption (606 CMR 7.04(8)(a)) is a parent's written religious objection or a
 *       physician's, nurse educator's or physician assistant's documentation that immunization is
 *       contraindicated. It must be signed, and by someone of the right role; otherwise UNSIGNED.
 * </ul>
 *
 * Fields that were not extracted are skipped: the rule reports only what it can see.
 */
final class ImmunizationRecordRule implements ReviewRule {

  static final String RECORD = "immunization-record";
  static final String EXEMPTION = "immunization-exemption";
  static final Set<String> PARENT_ROLES = Set.of("parent", "guardian", "legal guardian");
  /** 7.04(8)(a) names "physician, nurse educator, or physician assistant"; 7.04(7)(a)13.a adds nurse practitioner. */
  static final Set<String> CLINICIAN_ROLES = Set.of(
      "physician", "doctor", "nurse educator", "nurse practitioner", "physician assistant", "physician's assistant");

  @Override
  public String ruleId() {
    return "DC-01:immunization-content";
  }

  @Override
  public String requirementId() {
    return "DC-01";
  }

  @Override
  public List<CandidateFinding> evaluate(PacketFacts facts) {
    List<CandidateFinding> out = new ArrayList<>();
    for (Document d : facts.documentsOfType(RECORD)) {
      String id = d.documentId();
      if (Fields.extracted(facts, id, "doseDates") && Fields.value(facts, id, "doseDates").isEmpty()) {
        out.add(new CandidateFinding(FindingType.MISSING,
            "Immunization record " + id + " lists no immunization dates",
            List.of(Fields.evidence(facts, id, "doseDates"))));
      }
    }
    for (Document d : facts.documentsOfType(EXEMPTION)) {
      exemption(facts, d.documentId()).ifPresent(out::add);
    }
    return out;
  }

  private Optional<CandidateFinding> exemption(PacketFacts facts, String id) {
    if (Fields.extracted(facts, id, "signerSignature") && Fields.value(facts, id, "signerSignature").isEmpty()) {
      return Optional.of(new CandidateFinding(FindingType.UNSIGNED,
          "Immunization exemption " + id + " is not signed", List.of(Fields.evidence(facts, id, "signerSignature"))));
    }
    Optional<String> kind = Fields.value(facts, id, "exemptionType").map(v -> v.toLowerCase(Locale.ROOT));
    Optional<String> role = Fields.value(facts, id, "signerRole").map(v -> v.toLowerCase(Locale.ROOT));
    if (kind.isEmpty() || role.isEmpty()) {
      return Optional.empty();
    }
    Set<String> allowed = kind.get().contains("religio") ? PARENT_ROLES
        : kind.get().contains("medic") ? CLINICIAN_ROLES : null;
    if (allowed == null || allowed.contains(role.get())) {
      return Optional.empty();
    }
    String needed = allowed == PARENT_ROLES ? "a parent or guardian" : "a physician, nurse educator, nurse practitioner or physician assistant";
    return Optional.of(new CandidateFinding(FindingType.UNSIGNED,
        "Immunization exemption " + id + " (" + kind.get() + ") is signed by a " + role.get() + ", not by " + needed,
        List.of(Fields.evidence(facts, id, "signerRole"))));
  }
}
