package org.enrollcheck.app.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.FindingType;
import org.junit.jupiter.api.Test;

class SummaryWriterTest {

  static ResultRow row(int config, String id, String split, int exp, int rep, int match, int unsup, long ms) {
    return new ResultRow(config, id, split, "generated", "COMPLETED", exp, rep, match, unsup, ms, 100, 50, 0.01, 2,
        null, Map.of(FindingType.MISSING, new Matcher.Tally(exp, rep, match)));
  }

  @Test
  void headlineUsesTheTestSplitAndComputesTheMetrics() {
    var rows = List.of(row(2, "a", "test", 2, 2, 1, 1, 1000), row(2, "b", "test", 2, 0, 0, 0, 3000),
        row(2, "c", "dev", 9, 9, 9, 0, 10));
    var md = SummaryWriter.render(new SummaryWriter.Meta("daycare-ma", "run", "now", "truth", "m", "medium", "memory",
        "abc", "set", 3, null), rows);
    assertThat(md).contains("## Headline: test split (2 packets)")
        .contains("| 2 · LLM + RAG + graph | 2 | 0 | 4 | 2 | 1 | 0.50 | 0.25 | 0.50 | 2.00 | 3.00 | 150 | 0.0200 |")
        .contains("| 2 · LLM + RAG + graph | MISSING | 4 | 2 | 1 | 0.50 | 0.25 |")
        .contains("## Dev split (1 packets, not a headline result)");
  }

  @Test
  void skippedRowsDoNotPullTheMeanTimeDown() {
    var skipped = new ResultRow(2, "s", "test", "generated", "SKIPPED", 1, 0, 0, 0, 0, 0, 0, 0, 0, "cap", Map.of());
    var md = SummaryWriter.render(new SummaryWriter.Meta("p", "r", "now", "claude", "m", "medium", "memory", "h", "set",
        2, null), List.of(row(2, "a", "test", 1, 1, 1, 0, 4000), skipped));
    assertThat(md).contains("| 2 · LLM + RAG + graph | 2 | 1 | 2 | 1 | 1 | 1.00 | 0.50 | 0.00 | 4.00 | 4.00 | 150 |");
  }

  @Test
  void csvHasOneRowPerPacketAndConfigWithQuotedErrors() {
    var r = new ResultRow(1, "a", "test", "hand-written", "FAILED", 1, 0, 0, 0, 5, 0, 0, 0, 1, "baseline: \"x\", y",
        Map.of());
    assertThat(SummaryWriter.csv(List.of(r))).isEqualTo(ResultRow.HEADER + "\n"
        + "1,a,test,hand-written,FAILED,1,0,0,0,5,0,0,0.0000,1,\"baseline: \"\"x\"\", y\"\n");
  }
}
