package org.enrollcheck.app.eval;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingType;

/**
 * SPEC section 9 matching: a reported finding matches an expected issue when requirementId and type
 * agree, plus documentId when the label names one (any of the finding's evidence documents). Each
 * expected issue matches at most once, and each finding at most once; the count is the largest such
 * matching (augmenting paths), so the order of findings never changes the score.
 */
public final class Matcher {

  private Matcher() {}

  /** Counts per finding type: expected issues, reported findings, matches. */
  public record Tally(int expected, int reported, int matched) {
    Tally plus(Tally o) {
      return new Tally(expected + o.expected, reported + o.reported, matched + o.matched);
    }
  }

  public record Result(int expected, int reported, int matched, Map<FindingType, Tally> byType) {}

  public static Result match(List<Finding> reported, List<ExpectedIssue> expected) {
    Map<FindingType, Tally> byType = new EnumMap<>(FindingType.class);
    reported.forEach(f -> byType.merge(f.type(), new Tally(0, 1, 0), Tally::plus));
    expected.forEach(e -> byType.merge(e.type(), new Tally(1, 0, 0), Tally::plus));
    int[] findingOf = new int[expected.size()];      // expected index -> finding index, or -1
    int[] expectedOf = new int[reported.size()];     // finding index -> expected index, or -1
    java.util.Arrays.fill(findingOf, -1);
    java.util.Arrays.fill(expectedOf, -1);
    int matched = 0;
    for (int e = 0; e < expected.size(); e++) {
      if (augment(e, reported, expected, findingOf, expectedOf, new boolean[reported.size()])) {
        matched++;
      }
    }
    for (int e = 0; e < expected.size(); e++) {
      if (findingOf[e] >= 0) {
        byType.merge(expected.get(e).type(), new Tally(0, 0, 1), Tally::plus);
      }
    }
    return new Result(expected.size(), reported.size(), matched, byType);
  }

  private static boolean augment(int e, List<Finding> reported, List<ExpectedIssue> expected, int[] findingOf,
      int[] expectedOf, boolean[] seen) {
    for (int f = 0; f < reported.size(); f++) {
      if (seen[f] || !matches(reported.get(f), expected.get(e))) {
        continue;
      }
      seen[f] = true;
      if (expectedOf[f] < 0 || augment(expectedOf[f], reported, expected, findingOf, expectedOf, seen)) {
        expectedOf[f] = e;
        findingOf[e] = f;
        return true;
      }
    }
    return false;
  }

  static boolean matches(Finding f, ExpectedIssue e) {
    if (!f.requirementId().equals(e.requirementId()) || f.type() != e.type()) {
      return false;
    }
    return e.documentId() == null
        || f.evidence().stream().map(Evidence::documentId).anyMatch(e.documentId()::equals);
  }
}
