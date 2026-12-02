package org.enrollcheck.app.eval;

import java.util.Map;
import org.enrollcheck.core.model.FindingType;

/** One packet under one configuration (results.csv). {@code status} is the session status, or SKIPPED. */
public record ResultRow(
    int config, String packetId, String split, String source, String status, int expected, int reported,
    int matched, int unsupported, long timeMs, long inputTokens, long outputTokens, double costUsd, int llmCalls,
    String error, Map<FindingType, Matcher.Tally> byType) {

  static final String HEADER = "config,packetId,split,source,status,expected,reported,matched,unsupported,"
      + "timeMs,inputTokens,outputTokens,costUsd,llmCalls,error";

  String csv() {
    return String.join(",", String.valueOf(config), packetId, split, source, status, String.valueOf(expected),
        String.valueOf(reported), String.valueOf(matched), String.valueOf(unsupported), String.valueOf(timeMs),
        String.valueOf(inputTokens), String.valueOf(outputTokens), String.format(java.util.Locale.ROOT, "%.4f", costUsd),
        String.valueOf(llmCalls), quote(error));
  }

  private static String quote(String s) {
    if (s == null || s.isEmpty()) {
      return "";
    }
    return "\"" + s.replace("\"", "\"\"").replaceAll("\\R", " ") + "\"";
  }
}
