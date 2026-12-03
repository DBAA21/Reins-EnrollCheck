package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.core.model.Citation;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.Test;

/** The presence standard check: a passing and a failing case. */
class PresenceCheckTest {

  private final RuleEngine engine = new RuleEngine(new FakePlugin());

  private RuleResult result(PacketFacts facts, String ruleId) {
    return engine.run(facts).stream().filter(r -> r.ruleId().equals(ruleId)).findFirst().orElseThrow();
  }

  @Test
  void passesWhenTheDocumentIsPresent() {
    var r = result(PacketFacts.withoutExtraction(TestPackets.complete()), "FP-01:presence");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.PASS);
    assertThat(r.findings()).isEmpty();
  }

  @Test
  void failsWithACitedMissingFindingWhenAbsent() {
    var r = result(PacketFacts.withoutExtraction(TestPackets.missingIdProof()), "FP-01:presence");

    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.origin()).isEqualTo(Origin.RULE);
      assertThat(f.requirementId()).isEqualTo("FP-01");
      assertThat(f.findingId()).isEqualTo("FP-01:presence#1");
      assertThat(f.summary()).isEqualTo("Proof of identity is missing.");
      assertThat(f.citations()).containsExactly(
          new Citation("FP-01:presence", "permit-rules#section-1-identity", "Section 1 Identity"));
      assertThat(f.evidence()).containsExactly(Evidence.absence(java.util.List.of("d1")));
    });
  }

  @Test
  void laterChecksAreSkippedWhenTheDocumentIsMissing() {
    var packet = TestPackets.packet("p").document("d2", "id_proof", "Name").build();
    var results = engine.run(PacketFacts.withoutExtraction(packet));
    assertThat(results).filteredOn(r -> r.requirementId().equals("FP-03"))
        .extracting(RuleResult::ruleId, RuleResult::outcome)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("FP-03:presence", RuleOutcome.FAIL),
            org.assertj.core.groups.Tuple.tuple("FP-03:signature", RuleOutcome.SKIPPED));
  }

  // M1 asserted NOT_IMPLEMENTED here; since M2 the signature check runs (owner-approved replacement).
  @Test
  void signatureIsIndeterminateWithoutExtraction() {
    var r = result(PacketFacts.withoutExtraction(TestPackets.complete()), "FP-03:signature");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.INDETERMINATE);
    assertThat(r.findings()).isEmpty();
  }

  @Test
  void signatureFailsWithUnsignedWhenBlank() {
    var facts = new PacketFacts(TestPackets.complete(), java.util.Map.of("d1",
        new org.enrollcheck.api.ExtractedDocument("d1", "request_form", java.util.Map.of(
            "holderSignature", new org.enrollcheck.api.ExtractedField(null, null, null)))));
    var r = result(facts, "FP-03:signature");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement()
        .satisfies(f -> {
          assertThat(f.type()).isEqualTo(FindingType.UNSIGNED);
          assertThat(f.summary()).isEqualTo("Permit request form is not signed.");
        });
  }
}
