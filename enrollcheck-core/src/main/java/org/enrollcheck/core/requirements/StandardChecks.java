package org.enrollcheck.core.requirements;

import java.util.List;
import java.util.Optional;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.spi.CandidateFinding;
import org.enrollcheck.core.spi.CheckSpec;
import org.enrollcheck.core.spi.PacketFacts;
import org.enrollcheck.core.spi.Requirement;
import org.enrollcheck.core.spi.RequirementSet;

/** The standard, domain-free checks declared in requirements.yaml (FR-11). */
final class StandardChecks {

  private StandardChecks() {}

  /** Empty optional: the check kind isn't implemented yet. Otherwise the findings (empty = pass). */
  static Optional<List<CandidateFinding>> run(
      CheckSpec check, Requirement requirement, RequirementSet set, PacketFacts facts) {
    return switch (check.kind()) {
      case "presence" -> Optional.of(presence(requirement, set, facts));
      default -> Optional.empty();
    };
  }

  /** MISSING when the packet has no document of the requirement's type. */
  static List<CandidateFinding> presence(Requirement requirement, RequirementSet set, PacketFacts facts) {
    if (!facts.documentsOfType(requirement.documentType()).isEmpty()) {
      return List.of();
    }
    String label = set.documentType(requirement.documentType())
        .map(t -> t.label())
        .orElse(requirement.documentType());
    return List.of(new CandidateFinding(
        FindingType.MISSING,
        label + " is missing from the packet",
        List.of(Evidence.absence(facts.packet().documentIds()))));
  }
}
