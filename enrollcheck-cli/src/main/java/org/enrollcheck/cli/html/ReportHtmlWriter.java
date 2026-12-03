package org.enrollcheck.cli.html;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.util.Json;

/**
 * Reads a report and its trajectory and writes the report page. Pages go to {@code report-html/} beside
 * {@code reports/} and {@code trajectories/}; like them, the folder is git-ignored (NFR-08).
 */
public final class ReportHtmlWriter {

  public static final String DIR = "report-html";

  private final PluginRegistry registry;
  private final ZoneId zone;

  public ReportHtmlWriter(PluginRegistry registry, ZoneId zone) {
    this.registry = registry;
    this.zone = zone;
  }

  /** {@code <outputDir>/report-html/<sessionId>.html}. */
  public static Path pagePath(Path outputDir, String sessionId) {
    return outputDir.resolve(DIR).resolve(sessionId + ".html");
  }

  /** For a review that just finished: the report is in memory, the trajectory at its recorded path. */
  public Path write(ReviewReport report, Path outputDir) throws IOException {
    Path trajectory = report.trajectoryPath() == null ? null : Path.of(report.trajectoryPath());
    return writeTo(report, readTrajectory(trajectory), pagePath(outputDir, report.sessionId()));
  }

  /**
   * For a report.json on disk. The trajectory is looked up at the path the report records, then beside the
   * reports folder ({@code ../trajectories/<sessionId>.jsonl}). The page goes to {@code outDir/<sessionId>.html}
   * when {@code outDir} is given, otherwise to {@code ../report-html/}.
   */
  public Path writeFromFile(Path reportJson, Path outDir) throws IOException {
    ReviewReport report = read(reportJson);
    Path reportsDir = reportJson.toAbsolutePath().getParent();
    Path base = reportsDir.getParent() == null ? reportsDir : reportsDir.getParent();
    Path recorded = report.trajectoryPath() == null ? null : Path.of(report.trajectoryPath());
    Path beside = base.resolve("trajectories").resolve(report.sessionId() + ".jsonl");
    Path trajectory = recorded != null && Files.isRegularFile(recorded) ? recorded : beside;
    return writeTo(report, readTrajectory(trajectory), pagePathFor(reportJson, report, outDir));
  }

  /** Where {@link #writeFromFile} puts the page for this report. */
  public Path pagePathFor(Path reportJson, Path outDir) throws IOException {
    return pagePathFor(reportJson, read(reportJson), outDir);
  }

  private static Path pagePathFor(Path reportJson, ReviewReport report, Path outDir) {
    Path reportsDir = reportJson.toAbsolutePath().getParent();
    Path base = reportsDir.getParent() == null ? reportsDir : reportsDir.getParent();
    return outDir != null ? outDir.resolve(report.sessionId() + ".html")
        : base.resolve(DIR).resolve(report.sessionId() + ".html");
  }

  private static ReviewReport read(Path reportJson) throws IOException {
    ReviewReport report = Json.mapper().readValue(reportJson.toFile(), ReviewReport.class);
    if (report.sessionId() == null) {
      throw new IOException(reportJson + " is not a review report (no sessionId)");
    }
    return report;
  }

  private Path writeTo(ReviewReport report, ReportHtml.TrajectoryInput trajectory, Path page) throws IOException {
    String html = ReportHtml.render(report, trajectory, registry.find(report.pluginId()), zone);
    Files.createDirectories(page.toAbsolutePath().getParent());
    Files.writeString(page, html, StandardCharsets.UTF_8);
    return page;
  }

  /** Lines that don't parse (such as a last line cut off at shutdown) are skipped and reported on the page. */
  static ReportHtml.TrajectoryInput readTrajectory(Path file) throws IOException {
    if (file == null || !Files.isRegularFile(file)) {
      return ReportHtml.TrajectoryInput.missing("The trajectory file for this session wasn't found"
          + (file == null ? "." : " at " + file + "."));
    }
    List<TrajectoryEvent> events = new ArrayList<>();
    int bad = 0;
    // Decoding with replacement: a line cut off inside a multi-byte character must not lose the whole file.
    String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    for (String line : text.split("\\R")) {
      if (line.isBlank()) {
        continue;
      }
      try {
        TrajectoryEvent e = Json.mapper().readValue(line, TrajectoryEvent.class);
        if (e.eventType() == null || e.timestamp() == null) {
          bad++;
        } else {
          events.add(e);
        }
      } catch (IOException e) {
        bad++;
      }
    }
    return new ReportHtml.TrajectoryInput(events, bad == 0 ? null
        : bad + (bad == 1 ? " line" : " lines") + " of " + file + " couldn't be read and " + (bad == 1 ? "is" : "are")
            + " left out.");
  }
}
