package org.enrollcheck.core.requirements;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.api.CandidateFinding;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.ReviewRule;
import org.enrollcheck.core.plugin.ScopedPlugin;

/**
 * Runs every applicable requirement's standard checks and the plugin's rules, in code, after field
 * extraction (FR-05, FR-11). Pure and deterministic: no I/O, no LLM, no clock.
 *
 * <p>Standard checks get the rule id {@code <requirementId>:<kind>}. Each finding gets the
 * requirement's citations and the id {@code <ruleId>#<n>}.
 */
public final class RuleEngine {

  private final EnrollCheckPlugin plugin;

  public RuleEngine(EnrollCheckPlugin plugin) {
    this.plugin = plugin;
  }

  /** Every requirement's checks and rules, in requirements.yaml order. */
  public List<RuleResult> run(PacketFacts facts) {
    List<RuleResult> results = new ArrayList<>();
    for (Requirement req : plugin.requirements().requirements()) {
      results.addAll(runOne(req, facts));
    }
    return results;
  }

  /**
   * One requirement's standard checks and plugin rules: what the Reviewer's {@code check_requirement} tool runs
   * (FR-11). Unknown ids give no results.
   */
  public List<RuleResult> runRequirement(PacketFacts facts, String requirementId) {
    return plugin.requirements().requirement(requirementId).map(req -> runOne(req, facts)).orElse(List.of());
  }

  private List<RuleResult> runOne(Requirement req, PacketFacts facts) {
    var set = plugin.requirements();
    List<RuleResult> results = new ArrayList<>();
    if (!req.appliesWhen().test(facts.packet().attributes())) {
      results.add(new RuleResult(req.id() + ":applies-when", req.id(), RuleOutcome.NOT_APPLICABLE, List.of()));
      return results;
    }
    boolean documentMissing = false;
    for (int index = 0; index < req.checks().size(); index++) {
      CheckSpec check = req.checks().get(index);
      String ruleId = req.id() + ":" + check.kind();
      if (documentMissing) {
        results.add(new RuleResult(ruleId, req.id(), RuleOutcome.SKIPPED, List.of()));
        continue;
      }
      Optional<StandardChecks.Outcome> found = StandardChecks.run(check, req, set, facts, plugin.calendar());
      if (found.isEmpty()) {
        results.add(new RuleResult(ruleId, req.id(), RuleOutcome.NOT_IMPLEMENTED, List.of()));
        continue;
      }
      results.add(toResult(ruleId, req, index, found.get().findings(), found.get().notes()));
      if (check.kind().equals("presence") && !found.get().findings().isEmpty()) {
        documentMissing = true;
      }
    }
    for (ReviewRule rule : plugin.rules()) {
      if (!rule.requirementId().equals(req.id())) {
        continue;
      }
      if (documentMissing) {
        results.add(new RuleResult(rule.ruleId(), req.id(), RuleOutcome.SKIPPED, List.of()));
      } else {
        results.add(toResult(rule.ruleId(), req, -1, rule.evaluate(facts), List.of()));
      }
    }
    return results;
  }

  /**
   * FAIL with findings; otherwise INDETERMINATE if something could not be checked; otherwise PASS. Findings cite the
   * requirement's passages and, for the {@code checkIndex}-th check an organization made stricter (KL-05), also the
   * organization's policy passage behind it; -1 for a plugin rule.
   */
  private RuleResult toResult(String ruleId, Requirement req, int checkIndex, List<CandidateFinding> candidates,
      List<String> notes) {
    if (candidates.isEmpty()) {
      return new RuleResult(ruleId, req.id(), notes.isEmpty() ? RuleOutcome.PASS : RuleOutcome.INDETERMINATE,
          List.of(), notes);
    }
    List<Citation> citations = citations(ruleId, req, plugin.corpus(),
        checkIndex < 0 ? List.of() : ScopedPlugin.mergedOf(plugin).extraCitations(req.id(), checkIndex));
    List<Finding> findings = new ArrayList<>();
    int n = 1;
    String label = plugin.requirements().documentType(req.documentType())
        .map(t -> t.label()).orElse(req.documentType());
    for (CandidateFinding c : candidates) {
      String summary = c.summary() != null ? c.summary() : FindingSummaries.of(c.type(), label);
      findings.add(new Finding(
          ruleId + "#" + n++, req.id(), ruleId, c.type(), Origin.RULE, summary, c.description(),
          c.evidence(), citations, FindingStatus.PROPOSED, null));
    }
    return new RuleResult(ruleId, req.id(), RuleOutcome.FAIL, findings, notes);
  }

  private static List<Citation> citations(String ruleId, Requirement req, Corpus corpus, List<String> extra) {
    List<Citation> out = new ArrayList<>();
    List<String> ids = new ArrayList<>(req.citations());
    extra.stream().filter(id -> !ids.contains(id)).forEach(ids::add);
    for (String chunkId : ids) {
      Passage p = corpus.passage(chunkId).orElseThrow(() -> new IllegalStateException(
          "requirement " + req.id() + " cites unknown chunk " + chunkId + " (PluginRegistry should have caught this)"));
      out.add(new Citation(ruleId, p.chunkId(), p.section()));
    }
    return out;
  }
}
