package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.spi.CandidateFinding;
import org.enrollcheck.core.spi.PacketFacts;
import org.enrollcheck.core.spi.ReviewRule;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.Test;

/** FR-05: a requirement whose condition is false yields no finding. */
class AppliesWhenTest {

  @Test
  void falseConditionYieldsNoFinding() {
    var packet = TestPackets.packet("p").attribute("visitor", "no")
        .document("d1", "request_form", "x").document("d2", "id_proof", "x").build();

    var results = new RuleEngine(new FakePlugin()).run(PacketFacts.withoutExtraction(packet));

    assertThat(results).filteredOn(r -> r.requirementId().equals("FP-02"))
        .singleElement()
        .satisfies(r -> {
          assertThat(r.outcome()).isEqualTo(RuleOutcome.NOT_APPLICABLE);
          assertThat(r.findings()).isEmpty();
        });
  }

  @Test
  void trueConditionChecksTheRequirement() {
    var packet = TestPackets.packet("p").attribute("visitor", "yes")
        .document("d1", "request_form", "x").document("d2", "id_proof", "x").build();

    var results = new RuleEngine(new FakePlugin()).run(PacketFacts.withoutExtraction(packet));

    assertThat(results).filteredOn(r -> r.requirementId().equals("FP-02"))
        .singleElement()
        .satisfies(r -> assertThat(r.findings()).extracting(f -> f.type()).containsExactly(FindingType.MISSING));
  }

  @Test
  void pluginRuleRunsOnlyForApplicableRequirements() {
    ReviewRule alwaysFails = new ReviewRule() {
      public String ruleId() { return "guest-pass-dated"; }
      public String requirementId() { return "FP-02"; }
      public List<CandidateFinding> evaluate(PacketFacts facts) {
        return List.of(new CandidateFinding(FindingType.EXPIRED, "old", List.of(Evidence.quote("d3", 1, "x"))));
      }
    };
    var plugin = new FakePlugin(List.of(alwaysFails), java.util.Set.of());
    var notVisitor = TestPackets.packet("p").document("d3", "guest_pass", "x").build();
    var visitor = TestPackets.packet("p").attribute("visitor", "yes").document("d3", "guest_pass", "x").build();

    assertThat(new RuleEngine(plugin).run(PacketFacts.withoutExtraction(notVisitor)))
        .noneMatch(r -> r.ruleId().equals("guest-pass-dated"));
    assertThat(new RuleEngine(plugin).run(PacketFacts.withoutExtraction(visitor)))
        .filteredOn(r -> r.ruleId().equals("guest-pass-dated"))
        .singleElement()
        .satisfies(r -> assertThat(r.findings()).singleElement()
            .satisfies(f -> assertThat(f.citations()).isNotEmpty()));
  }
}
