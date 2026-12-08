package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.ORG;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.POLICY;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.add;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.changes;
import static org.enrollcheck.core.requirements.OrgRequirementFixtures.tighten;
import static org.enrollcheck.core.testkit.ChecksPlugin.doc;
import static org.enrollcheck.core.testkit.ChecksPlugin.facts;

import java.util.List;
import java.util.Set;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.api.ReviewRule;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/**
 * KL-04, KL-05: each new or changed check, passing and failing, in code (FR-11). Findings of a tightened check cite
 * the regulation and the organization's policy; other findings of the same requirement cite only the regulation.
 */
class OrgRequirementRuleTest {

  static final Passage POLICY_PASSAGE = new Passage(POLICY, "Forms", "Our forms are renewed every six months.", "Ours");

  static EnrollCheckPlugin scoped(EnrollCheckPlugin plugin, OrgRequirement... changes) {
    return ScopedPlugin.of(plugin, ORG, OrgKnowledge.of(ORG, plugin.id(), List.of(POLICY_PASSAGE)),
        changes(plugin.id(), changes));
  }

  static RuleResult run(EnrollCheckPlugin plugin, PacketFacts facts, String ruleId) {
    return new RuleEngine(plugin).run(facts).stream().filter(r -> r.ruleId().equals(ruleId)).findFirst()
        .orElseThrow(() -> new AssertionError("no result for " + ruleId));
  }

  // ---- added requirement: presence ---------------------------------------------------------------------------

  @Test
  void anAddedRequirementFailsWithMissingCitingThePolicy() {
    var plugin = scoped(new ChecksPlugin(), add(1, "card"));
    Packet p = ChecksPlugin.packet("p").document("d1", "form", "x").build();
    var r = run(plugin, facts(p), "ORG-1:presence");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.findingId()).isEqualTo("ORG-1:presence#1");
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.citations()).containsExactly(new Citation("ORG-1:presence", POLICY, "Forms"));
    });
  }

  @Test
  void anAddedRequirementPassesWithItsDocument() {
    var plugin = scoped(new ChecksPlugin(), add(1, "card"));
    Packet p = ChecksPlugin.packet("p").document("d1", "card", "x").build();
    assertThat(run(plugin, facts(p), "ORG-1:presence").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  // ---- tightened expiry (months) -------------------------------------------------------------------------------

  /** As of 2026-09-01: issued 8 months earlier. */
  static PacketFacts issued(String date) {
    Packet p = ChecksPlugin.packet("p").document("d1", "form", "x").build();
    return facts(p, doc("d1", "form", "issueDate", date));
  }

  @Test
  void aTightenedExpiryFailsCitingRegulationAndPolicy() {
    var plugin = scoped(new ChecksPlugin(), tighten("FC-EXP", "expiry", "issueDate", "months", 6));
    // Within the checklist's 12 months, beyond the organization's 6.
    assertThat(run(new ChecksPlugin(), issued("2026-01-01"), "FC-EXP:expiry").outcome()).isEqualTo(RuleOutcome.PASS);
    var r = run(plugin, issued("2026-01-01"), "FC-EXP:expiry");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.EXPIRED);
      assertThat(f.citations()).extracting(Citation::chunkId).containsExactly("check-rules#rule-2", POLICY);
    });
  }

  @Test
  void aTightenedExpiryPassesInsideTheStricterWindow() {
    var plugin = scoped(new ChecksPlugin(), tighten("FC-EXP", "expiry", "issueDate", "months", 6));
    assertThat(run(plugin, issued("2026-04-01"), "FC-EXP:expiry").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  // ---- tightened deadline (business days) ---------------------------------------------------------------------

  /** Start Friday 2026-08-14; 1 business day later is Monday 2026-08-17, 3 later is Wednesday 2026-08-19. */
  static PacketFacts filed(String date) {
    Packet p = ChecksPlugin.packet("p").attribute("startDate", "2026-08-14").document("d1", "form", "x").build();
    return facts(p, doc("d1", "form", "filedDate", date));
  }

  @Test
  void aTightenedDeadlineFailsAfterTheStricterDay() {
    var plugin = scoped(new ChecksPlugin(), tighten("FC-DL", "deadline", "filedDate", "businessDays", 1));
    assertThat(run(new ChecksPlugin(), filed("2026-08-18"), "FC-DL:deadline").outcome()).isEqualTo(RuleOutcome.PASS);
    var r = run(plugin, filed("2026-08-18"), "FC-DL:deadline");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.LATE);
      assertThat(f.citations()).extracting(Citation::chunkId).containsExactly("check-rules#rule-3", POLICY);
    });
  }

  @Test
  void aTightenedDeadlinePassesOnTheStricterDay() {
    var plugin = scoped(new ChecksPlugin(), tighten("FC-DL", "deadline", "filedDate", "businessDays", 1));
    assertThat(run(plugin, filed("2026-08-17"), "FC-DL:deadline").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  // ---- years as months; a presence finding of a tightened requirement -------------------------------------------

  /** A neutral plugin whose one requirement is valid for 2 years. */
  static final class YearsPlugin implements EnrollCheckPlugin {
    @Override
    public String id() {
      return "fake-years";
    }

    @Override
    public RequirementSet requirements() {
      return OrgRequirementFixtures.years();
    }

    @Override
    public List<ReviewRule> rules() {
      return List.of();
    }

    @Override
    public Corpus corpus() {
      return Corpus.fromMarkdown("rules", "## Years\nA request form is valid for two years.\n");
    }

    @Override
    public Set<ActionType> actionsRequiringApproval() {
      return Set.of();
    }
  }

  @Test
  void yearsTightenedToMonthsExpireAtTheStricterValue() {
    var plugin = scoped(new YearsPlugin(), tighten("FY-01", "expiry", "issueDate", "years", 18));
    Packet p = ChecksPlugin.packet("p").plugin("fake-years").document("d1", "form", "x").build();
    var twentyMonths = facts(p, doc("d1", "form", "issueDate", "2025-01-01"));
    assertThat(run(new YearsPlugin(), twentyMonths, "FY-01:expiry").outcome()).isEqualTo(RuleOutcome.PASS);
    assertThat(run(plugin, twentyMonths, "FY-01:expiry").outcome()).isEqualTo(RuleOutcome.FAIL);
    var sixteenMonths = facts(p, doc("d1", "form", "issueDate", "2025-05-01"));
    assertThat(run(plugin, sixteenMonths, "FY-01:expiry").outcome()).isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void aMissingDocumentOfATightenedRequirementCitesOnlyTheRegulation() {
    var plugin = scoped(new YearsPlugin(), tighten("FY-01", "expiry", "issueDate", "years", 18));
    Packet p = ChecksPlugin.packet("p").plugin("fake-years").build();
    var r = run(plugin, facts(p), "FY-01:presence");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> assertThat(f.citations()).extracting(Citation::chunkId)
        .containsExactly("rules#years"));
  }
}
