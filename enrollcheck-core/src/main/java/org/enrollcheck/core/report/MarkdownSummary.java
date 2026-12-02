package org.enrollcheck.core.report;

import java.util.stream.Collectors;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.ReviewReport;

/** The Markdown summary the CLI prints after a review (FR-22). */
public final class MarkdownSummary {

  private MarkdownSummary() {}

  public static String render(ReviewReport r, String reportFile) {
    StringBuilder sb = new StringBuilder();
    sb.append("# Review of packet ").append(r.packetId()).append("\n\n");
    sb.append("- Status: ").append(r.status());
    if (r.error() != null) {
      sb.append(" (").append(r.error()).append(')');
    }
    sb.append("\n- Plugin: ").append(r.pluginId()).append("\n- Model: ").append(r.model()).append('\n');
    sb.append(String.format("- Usage: %d LLM calls, %d tool steps, %d in / %d out tokens, $%.4f%n",
        r.usage().llmCalls(), r.usage().toolSteps(), r.usage().inputTokens(), r.usage().outputTokens(),
        r.usage().costUsd()));
    sb.append("\n## Findings (").append(r.findings().size()).append(")\n\n");
    if (r.findings().isEmpty()) {
      sb.append("No issues found.\n");
    }
    for (Finding f : r.findings()) {
      sb.append("- **").append(f.type()).append("** ").append(f.requirementId()).append(": ").append(f.description())
          .append(" [").append(f.status()).append(", ").append(f.origin()).append("]\n");
      if (f.status() == org.enrollcheck.core.model.FindingStatus.UNVERIFIED) {
        sb.append("  - Needs review: the second check disagreed: ").append(f.verdictReason()).append('\n');
      }
      sb.append("  - Citations: ").append(f.citations().stream()
          .map(c -> c.section() + " (" + c.chunkId() + ")").collect(Collectors.joining("; "))).append('\n');
      sb.append("  - Evidence: ").append(f.evidence().stream().map(MarkdownSummary::evidence)
          .collect(Collectors.joining("; "))).append('\n');
    }
    sb.append("\n## Actions (").append(r.actions().size()).append(")\n\n");
    for (Action a : r.actions()) {
      sb.append("- ").append(a.actionType()).append(" to ").append(a.recipientRole()).append(": ").append(a.status());
      if (a.decidedBy() != null) {
        sb.append(" by ").append(a.decidedBy());
      }
      if (a.outboxFile() != null) {
        sb.append(", saved to ").append(a.outboxFile()).append(" (not sent)");
      }
      sb.append('\n');
    }
    sb.append("\nReport: ").append(reportFile).append("\nTrajectory: ").append(r.trajectoryPath()).append('\n');
    return sb.toString();
  }

  private static String evidence(Evidence e) {
    if (e.isAbsence()) {
      return "not in packet (documents: " + String.join(", ", e.packetDocuments()) + ")";
    }
    if (e.isBlankField()) {
      return e.documentId() + (e.page() != null ? " p." + e.page() : "") + ": field " + e.field() + " is blank";
    }
    return e.documentId() + " p." + e.page() + ": \"" + e.quote() + "\"";
  }
}
