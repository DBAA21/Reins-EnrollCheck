package org.enrollcheck.core.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.util.Json;

/** Writes report.json for a session (FR-22). Blocking file I/O: call it on the blocking dispatcher. */
public final class ReportWriter {

  public static final String SCHEMA_RESOURCE = "schema/report.schema.json";

  private ReportWriter() {}

  public static Path reportPath(Path outputDir, String sessionId) {
    return outputDir.resolve("reports").resolve(sessionId + ".json");
  }

  public static Path trajectoryPath(Path outputDir, String sessionId) {
    return outputDir.resolve("trajectories").resolve(sessionId + ".jsonl");
  }

  public static Path write(Path outputDir, ReviewReport report) throws IOException {
    Path file = reportPath(outputDir, report.sessionId());
    Files.createDirectories(file.getParent());
    Json.mapper().writerWithDefaultPrettyPrinter().writeValue(file.toFile(), report);
    return file;
  }
}
