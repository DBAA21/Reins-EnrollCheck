package org.enrollcheck.app.eval;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingType;

/**
 * SPEC section 9 matching: a reported finding matches an expected issue when requirementId and type
 * agree, plus documentId when the label names one (any of the finding's evidence documents). Each
 * expected issue matches at most once, and each finding at most once. Label-pinned issues are matched
 * first, so a finding is not spent on a loose label when it is the only one fitting a pinned label.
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
    boolean[] used = new boolean[reported.size()];
    Map<FindingType, Tally> byType = new EnumMap<>(FindingType.class);
    reported.forEach(f -> byType.merge(f.type(), new Tally(0, 1, 0), Tally::plus));
    expected.forEach(e -> byType.merge(e.type(), new Tally(1, 0, 0), Tally::plus));
    List<ExpectedIssue> order = new ArrayList<>(expected.stream().filter(e -> e.documentId() != null).toList());
    order.addAll(expected.stream().filter(e -> e.documentId() == null).toList());
    int matched = 0;
    for (ExpectedIssue e : order) {
      for (int i = 0; i < reported.size(); i++) {
        if (!used[i] && matches(reported.get(i), e)) {
          used[i] = true;
          matched++;
          byType.merge(e.type(), new Tally(0, 0, 1), Tally::plus);
          break;
        }
      }
    }
    return new Result(expected.size(), reported.size(), matched, byType);
  }

  static boolean matches(Finding f, ExpectedIssue e) {
    if (!f.requirementId().equals(e.requirementId()) || f.type() != e.type()) {
      return false;
    }
    return e.documentId() == null
        || f.evidence().stream().map(Evidence::documentId).anyMatch(e.documentId()::equals);
  }
}
