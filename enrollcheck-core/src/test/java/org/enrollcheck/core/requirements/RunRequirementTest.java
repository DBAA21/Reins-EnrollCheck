package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.Test;

/** FR-11: RuleEngine.runRequirement, what the check_requirement tool runs. */
class RunRequirementTest {

  private final RuleEngine engine = new RuleEngine(new FakePlugin());

  @Test
  void runsOnlyThatRequirementsChecks() {
    var results = engine.runRequirement(PacketFacts.withoutExtraction(TestPackets.missingIdProof()), "FP-01");
    assertThat(results).extracting(RuleResult::ruleId).containsExactly("FP-01:presence");
    assertThat(results.get(0).outcome()).isEqualTo(RuleOutcome.FAIL);
  }

  @Test
  void aRequirementThatDoesNotApplyGivesOneNotApplicableResult() {
    // FP-02 applies only to visitors; this packet's applicant is not one.
    var results = engine.runRequirement(PacketFacts.withoutExtraction(TestPackets.complete()), "FP-02");
    assertThat(results).singleElement().satisfies(r -> {
      assertThat(r.ruleId()).isEqualTo("FP-02:applies-when");
      assertThat(r.outcome()).isEqualTo(RuleOutcome.NOT_APPLICABLE);
    });
  }

  @Test
  void anUnknownRequirementGivesNoResults() {
    assertThat(engine.runRequirement(PacketFacts.withoutExtraction(TestPackets.complete()), "XX-99")).isEmpty();
  }

  @Test
  void runIsEveryRequirementInOrder() {
    var facts = PacketFacts.withoutExtraction(TestPackets.missingIdProof());
    var all = engine.run(facts);
    var oneByOne = new java.util.ArrayList<RuleResult>();
    for (var r : new FakePlugin().requirements().requirements()) {
      oneByOne.addAll(engine.runRequirement(facts, r.id()));
    }
    assertThat(all).isEqualTo(oneByOne);
  }
}
