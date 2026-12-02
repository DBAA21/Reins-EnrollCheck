package org.enrollcheck.app.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.junit.jupiter.api.Test;

/** SPEC section 9 matching rules. */
class MatcherTest {

  static Finding f(String req, FindingType type, String doc) {
    Evidence e = doc == null ? Evidence.absence(List.of("d1")) : Evidence.quote(doc, 1, "q");
    return new Finding("x", req, "r", type, Origin.RULE, "d", List.of(e), List.of(new Citation("r", "c", "s")),
        FindingStatus.PROPOSED, null);
  }

  @Test
  void requirementAndTypeMustAgree() {
    var r = Matcher.match(List.of(f("DC-02", FindingType.MISSING, null), f("DC-02", FindingType.EXPIRED, "d3")),
        List.of(new ExpectedIssue("DC-02", FindingType.MISSING, null)));
    assertThat(r.matched()).isEqualTo(1);
    assertThat(r.reported()).isEqualTo(2);
    assertThat(r.expected()).isEqualTo(1);
  }

  @Test
  void aLabeledDocumentMustBeAmongTheEvidence() {
    var expected = List.of(new ExpectedIssue("DC-02", FindingType.EXPIRED, "d3"));
    assertThat(Matcher.match(List.of(f("DC-02", FindingType.EXPIRED, "d2")), expected).matched()).isZero();
    assertThat(Matcher.match(List.of(f("DC-02", FindingType.EXPIRED, "d3")), expected).matched()).isEqualTo(1);
  }

  @Test
  void eachExpectedIssueAndEachFindingMatchesAtMostOnce() {
    var dup = List.of(f("DC-05", FindingType.INCONSISTENT, "d1"), f("DC-05", FindingType.INCONSISTENT, "d3"));
    var r = Matcher.match(dup, List.of(new ExpectedIssue("DC-05", FindingType.INCONSISTENT, null)));
    assertThat(r.matched()).isEqualTo(1);
    assertThat(r.byType().get(FindingType.INCONSISTENT)).isEqualTo(new Matcher.Tally(1, 2, 1));
  }

  @Test
  void theCountIsTheLargestMatchingWhateverTheFindingOrder() {
    Finding a = new Finding("a", "DC-05", "r", FindingType.INCONSISTENT, Origin.LLM, "d",
        List.of(Evidence.quote("d1", 1, "q"), Evidence.quote("d2", 1, "q")), List.of(new Citation("r", "c", "s")),
        FindingStatus.PROPOSED, null);
    Finding b = f("DC-05", FindingType.INCONSISTENT, "d1");
    var expected = List.of(new ExpectedIssue("DC-05", FindingType.INCONSISTENT, "d1"),
        new ExpectedIssue("DC-05", FindingType.INCONSISTENT, "d2"));
    assertThat(Matcher.match(List.of(a, b), expected).matched()).isEqualTo(2);
    assertThat(Matcher.match(List.of(b, a), expected).matched()).isEqualTo(2);
  }

  @Test
  void pinnedLabelsAreMatchedFirst() {
    // One finding on d3; the pinned label needs exactly it, the loose label could take any.
    var r = Matcher.match(List.of(f("DC-01", FindingType.UNSIGNED, "d3"), f("DC-01", FindingType.UNSIGNED, "d2")),
        List.of(new ExpectedIssue("DC-01", FindingType.UNSIGNED, null),
            new ExpectedIssue("DC-01", FindingType.UNSIGNED, "d3")));
    assertThat(r.matched()).isEqualTo(2);
  }
}
