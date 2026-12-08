package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.api.ReviewRule;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.RequirementOverride;
import org.junit.jupiter.api.Test;

/**
 * Owner decision 11 (review H4, H5, M3): a stricter value that no longer applies (the plugin became at least as strict,
 * or no longer has the check) is not reported as a change, so the screen offers "Make stricter" again and a new value
 * or a policy removal retires it; a validity in years is shown in months.
 */
class RequirementViewsTest {

  static final OrgId ORG = OrgId.random();
  static final String CHUNK = "policy:" + UUID.randomUUID() + "#1";

  /** A neutral plugin: one form, valid for {@code validFor} {@code unit}. */
  static EnrollCheckPlugin plugin(int validFor, String unit) {
    var set = new RequirementSet("fake-views", "Fake views", List.of(),
        List.of(new DocumentTypeDef("form", "Request form", List.of("issueDate"))),
        List.of(new Requirement("FV-01", "Request form on file and current", "form", new AppliesWhen.Always(),
            List.of(new CheckSpec("presence", Map.of()),
                new CheckSpec("expiry", Map.of("field", "issueDate", "validFor", validFor, "unit", unit))),
            List.of("rules#forms"))));
    return new EnrollCheckPlugin() {
      @Override
      public String id() {
        return "fake-views";
      }

      @Override
      public RequirementSet requirements() {
        return set;
      }

      @Override
      public List<ReviewRule> rules() {
        return List.of();
      }

      @Override
      public Corpus corpus() {
        return new Corpus(List.of(new Passage("rules#forms", "Forms", "Forms are current.")));
      }

      @Override
      public Set<ActionType> actionsRequiringApproval() {
        return Set.of();
      }
    };
  }

  static RequirementOverride tightened(String field, String unit, long value) {
    return new RequirementOverride(UUID.randomUUID(), ORG, "fake-views", RequirementOverride.Kind.TIGHTEN, "FV-01",
        "expiry", field, unit, unit.equals("years") ? "months" : unit, 1, value, 12L, null, null,
        UUID.fromString(CHUNK.substring(7, 43)), CHUNK, Instant.now(), "ria", null, null);
  }

  static RequirementViews.Limit limit(EnrollCheckPlugin p, RequirementOverride o) {
    return RequirementViews.group(p, List.of(o)).requirements().get(0).checks().get(1).limit();
  }

  @Test
  void anApplyingValueIsReported() {
    var o = tightened("issueDate", "months", 6);
    assertThat(limit(plugin(12, "months"), o))
        .isEqualTo(new RequirementViews.Limit(6, "months", 12, o.id().toString(), CHUNK));
    assertThat(RequirementRepository.superseded(new PluginRegistry(List.of(plugin(12, "months"))), o)).isFalse();
  }

  @Test
  void aValueThePluginCaughtUpWithIsNotReportedAndIsSuperseded() {
    var o = tightened("issueDate", "months", 6);
    assertThat(limit(plugin(4, "months"), o)).isEqualTo(new RequirementViews.Limit(4, "months", 4, null, null));
    assertThat(limit(plugin(6, "months"), o)).isEqualTo(new RequirementViews.Limit(6, "months", 6, null, null));
    assertThat(RequirementRepository.superseded(new PluginRegistry(List.of(plugin(4, "months"))), o)).isTrue();
  }

  @Test
  void aStaleValueIsNotReportedAndIsSuperseded() {
    var o = tightened("filedDate", "months", 6);
    assertThat(limit(plugin(12, "months"), o)).isEqualTo(new RequirementViews.Limit(12, "months", 12, null, null));
    assertThat(RequirementRepository.superseded(new PluginRegistry(List.of(plugin(12, "months"))), o)).isTrue();
    assertThat(RequirementRepository.superseded(new PluginRegistry(List.of()), o)).as("checklist removed").isTrue();
  }

  @Test
  void yearsAreShownInMonths() {
    var view = RequirementViews.group(plugin(2, "years"), List.of()).requirements().get(0).checks().get(1);
    assertThat(view.summary()).isEqualTo("No older than 2 years");
    assertThat(view.limit()).isEqualTo(new RequirementViews.Limit(24, "months", 24, null, null));
    var o = tightened("issueDate", "years", 18);
    var stricter = RequirementViews.group(plugin(2, "years"), List.of(o)).requirements().get(0).checks().get(1);
    assertThat(stricter.summary()).isEqualTo("No older than 18 months");
    assertThat(stricter.limit()).isEqualTo(new RequirementViews.Limit(18, "months", 24, o.id().toString(), CHUNK));
  }

  @Test
  void anAddedRequirementNeverSupersedes() {
    var added = new RequirementOverride(UUID.randomUUID(), ORG, "fake-views", RequirementOverride.Kind.ADD, "ORG-1",
        null, null, null, null, null, null, null, "Our form", "form", UUID.fromString(CHUNK.substring(7, 43)), CHUNK,
        Instant.now(), "ria", null, null);
    assertThat(RequirementRepository.superseded(new PluginRegistry(List.of()), added)).isFalse();
  }
}
