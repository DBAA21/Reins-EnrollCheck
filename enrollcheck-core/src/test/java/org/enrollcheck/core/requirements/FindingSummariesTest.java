package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.enrollcheck.api.CandidateFinding;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.ReviewRule;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.Test;

/** FR-10: every rule finding carries one plain sentence; a rule may word its own. */
class FindingSummariesTest {

  @Test
  void everyTypeHasASentenceBuiltFromTheDocumentLabel() {
    assertThat(FindingSummaries.of(FindingType.MISSING, "Proof of identity")).isEqualTo("Proof of identity is missing.");
    assertThat(FindingSummaries.of(FindingType.EXPIRED, "Guest pass")).isEqualTo("Guest pass is out of date.");
    assertThat(FindingSummaries.of(FindingType.UNSIGNED, "Guest pass")).isEqualTo("Guest pass is not signed.");
    assertThat(FindingSummaries.of(FindingType.LATE, "Guest pass")).isEqualTo("Guest pass was completed after its deadline.");
    assertThat(FindingSummaries.of(FindingType.INCONSISTENT, "Guest pass")).isEqualTo("The documents don't match each other.");
  }

  private static ReviewRule rule(String summary) {
    return new ReviewRule() {
      public String ruleId() {
        return "FP-01:custom";
      }

      public String requirementId() {
        return "FP-01";
      }

      public List<CandidateFinding> evaluate(PacketFacts facts) {
        return List.of(new CandidateFinding(FindingType.EXPIRED, summary, "issueDate 2020-01-01 is past 90 days",
            List.of(Evidence.quote("d2", 1, "Name"))));
      }
    };
  }

  private static org.enrollcheck.core.model.Finding custom(ReviewRule rule) {
    var plugin = new FakePlugin(List.of(rule), Set.of(FakePlugin.REMINDER));
    var packet = TestPackets.packet("p").document("d2", "id_proof", "Name").build();
    return new RuleEngine(plugin).run(PacketFacts.withoutExtraction(packet)).stream()
        .filter(r -> r.ruleId().equals("FP-01:custom")).findFirst().orElseThrow().findings().get(0);
  }

  @Test
  void aRulesOwnSummaryIsKept() {
    var f = custom(rule("The proof of identity is older than 90 days."));
    assertThat(f.summary()).isEqualTo("The proof of identity is older than 90 days.");
    assertThat(f.description()).isEqualTo("issueDate 2020-01-01 is past 90 days");
  }

  @Test
  void withoutOneTheCoreWritesIt() {
    assertThat(custom(rule(null)).summary()).isEqualTo("Proof of identity is out of date.");
  }
}
