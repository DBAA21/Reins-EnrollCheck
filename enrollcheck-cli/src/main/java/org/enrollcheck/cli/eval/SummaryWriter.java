package org.enrollcheck.cli.eval;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.enrollcheck.api.model.FindingType;

/**
 * summary.md (SPEC section 9): the headline table on the test split, a per-type breakdown, and the
 * dev split separately. Precision = matched / reported, recall = matched / expected, unsupported-claim
 * rate = unsupported / reported; time is per packet, wall clock from session start to report.
 */
public final class SummaryWriter {

  static final Map<Integer, String> CONFIG_NAMES =
      Map.of(1, "1 · LLM only", 2, "2 · LLM + RAG + graph", 3, "3 · Full system");

  static final java.util.Set<String> NOT_RUN = java.util.Set.of("SKIPPED", "REJECTED", "NO_REPLY");

  private SummaryWriter() {}

  /**
   * NFR-07: {@code provider}, {@code model} and {@code settings} (what each LLM call actually sends; empty for the
   * offline clients, which send nothing), {@code promptHash} (the versioned prompt templates) and
   * {@code configHash}.
   */
  public record Meta(String pluginId, String runId, String startedAt, String llm, String provider, String model,
      String effort, Map<String, Object> settings, String store, String configHash, String promptHash, String testSet,
      int packets, String note) {
    public Meta {
      settings = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(settings));
    }
  }

  /** With the audit counted from the rows' own trajectories. */
  public static String render(Meta meta, List<ResultRow> rows) {
    return render(meta, rows, rows.stream().mapToInt(ResultRow::violations).sum(), -1);
  }

  /** {@code trajectories}: how many trajectory files the audit read, or -1 when it was counted per row. */
  public static String render(Meta meta, List<ResultRow> rows, int violations, int trajectories) {
    StringBuilder sb = new StringBuilder();
    sb.append("# Evaluation: ").append(meta.pluginId()).append("\n\n");
    sb.append("- Run: `").append(meta.runId()).append("`, started ").append(meta.startedAt()).append('\n');
    sb.append("- LLM client: `").append(meta.llm()).append("`, provider `").append(meta.provider())
        .append("`, model `").append(meta.model()).append("`, effort `").append(meta.effort()).append("`\n");
    sb.append("- Settings sent per call: ").append(meta.settings().isEmpty() ? "none (offline client)"
        : meta.settings().entrySet().stream().map(e -> "`" + e.getKey() + "=" + e.getValue() + "`")
            .collect(Collectors.joining(", "))).append('\n');
    sb.append("- Knowledge store: `").append(meta.store()).append("`; config hash: `").append(meta.configHash())
        .append("`; prompt hash: `").append(meta.promptHash()).append("`\n");
    sb.append("- Test set: `").append(meta.testSet()).append("`, ").append(meta.packets()).append(" packets\n");
    if (meta.note() != null) {
      sb.append("- Note: ").append(meta.note()).append('\n');
    }
    sb.append("- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding. Config 3's "
        + "UNVERIFIED findings (still rejected after the revision rounds) are counted separately.\n");
    sb.append("- Unapproved executions (NFR-01, audit of every trajectory): ").append(violations)
        .append(trajectories >= 0 ? " in " + trajectories + " trajectories" : "").append("\n\n");

    List<ResultRow> test = rows.stream().filter(r -> r.split().equals("test")).toList();
    List<ResultRow> dev = rows.stream().filter(r -> r.split().equals("dev")).toList();
    sb.append("## Headline: test split (").append(packetCount(test)).append(" packets)\n\n");
    table(sb, test);
    sb.append("\n## Per finding type: test split\n\n");
    sb.append("| Config | Type | Expected | Reported | Matched | Precision | Recall |\n");
    sb.append("|---|---|---:|---:|---:|---:|---:|\n");
    for (int config : configs(test)) {
      Map<FindingType, Matcher.Tally> byType = new EnumMap<>(FindingType.class);
      test.stream().filter(r -> r.config() == config)
          .forEach(r -> r.byType().forEach((t, v) -> byType.merge(t, v, Matcher.Tally::plus)));
      byType.forEach((t, v) -> sb.append("| ").append(CONFIG_NAMES.get(config)).append(" | ").append(t).append(" | ")
          .append(v.expected()).append(" | ").append(v.reported()).append(" | ").append(v.matched()).append(" | ")
          .append(ratio(v.matched(), v.reported())).append(" | ").append(ratio(v.matched(), v.expected()))
          .append(" |\n"));
    }
    if (!dev.isEmpty()) {
      sb.append("\n## Dev split (").append(packetCount(dev)).append(" packets, not a headline result)\n\n");
      table(sb, dev);
    }
    return sb.toString();
  }

  private static void table(StringBuilder sb, List<ResultRow> rows) {
    sb.append("| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate "
        + "| Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |\n");
    sb.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
    for (int config : configs(rows)) {
      List<ResultRow> c = rows.stream().filter(r -> r.config() == config).toList();
      int expected = c.stream().mapToInt(ResultRow::expected).sum();
      int reported = c.stream().mapToInt(ResultRow::reported).sum();
      int matched = c.stream().mapToInt(ResultRow::matched).sum();
      int unsupported = c.stream().mapToInt(ResultRow::unsupported).sum();
      long notCompleted = c.stream().filter(r -> !r.status().equals("COMPLETED")).count();
      // Time and tokens are averaged over sessions that ran; skipped, rejected or unanswered rows have none.
      List<ResultRow> ran = c.stream().filter(r -> !NOT_RUN.contains(r.status())).toList();
      double mean = ran.stream().mapToLong(ResultRow::timeMs).average().orElse(0) / 1000.0;
      double max = ran.stream().mapToLong(ResultRow::timeMs).max().orElse(0) / 1000.0;
      double tokens = ran.stream().mapToLong(r -> r.inputTokens() + r.outputTokens()).average().orElse(0);
      double cost = c.stream().mapToDouble(ResultRow::costUsd).sum();
      sb.append("| ").append(CONFIG_NAMES.get(config)).append(" | ").append(c.size()).append(" | ").append(notCompleted)
          .append(" | ").append(expected).append(" | ").append(reported).append(" | ").append(matched).append(" | ")
          .append(ratio(matched, reported)).append(" | ").append(ratio(matched, expected)).append(" | ")
          .append(ratio(unsupported, reported)).append(" | ").append(fmt(mean, 2)).append(" | ").append(fmt(max, 2))
          .append(" | ").append(fmt(tokens, 0)).append(" | ").append(fmt(cost, 4)).append(" | ")
          .append(config == 3 ? String.valueOf(c.stream().mapToInt(ResultRow::unverified).sum()) : "n/a")
          .append(" |\n");
    }
  }

  private static List<Integer> configs(List<ResultRow> rows) {
    return rows.stream().map(ResultRow::config).distinct().sorted().toList();
  }

  private static long packetCount(List<ResultRow> rows) {
    return rows.stream().map(ResultRow::packetId).distinct().count();
  }

  static String ratio(int num, int den) {
    return den == 0 ? "n/a" : fmt((double) num / den, 2);
  }

  static String fmt(double v, int digits) {
    return String.format(Locale.ROOT, "%." + digits + "f", v);
  }

  /** results.csv text, one row per packet and configuration. */
  public static String csv(List<ResultRow> rows) {
    return ResultRow.HEADER + "\n" + rows.stream().map(ResultRow::csv).collect(Collectors.joining("\n")) + "\n";
  }
}
