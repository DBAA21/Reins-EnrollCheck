package org.enrollcheck.core.report;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.store.AuditSink;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.util.Json;

/**
 * The audit log as one JSONL file per session under {@code <outputDir>/trajectories/} (FR-21's export format). Used by
 * the CLI, the evaluation harness and tests, which have no organizations; the web app uses the audit store. A local
 * developer export: one of the few core classes that touch files directly (DECISIONS "File storage behind an
 * interface").
 */
public final class JsonlAuditSink implements AuditSink {

  private final Path outputDir;

  public JsonlAuditSink(Path outputDir) {
    this.outputDir = outputDir;
  }

  @Override
  public void append(OrgId orgId, TrajectoryEvent event) {
    Path file = ReportWriter.trajectoryPath(outputDir, event.sessionId());
    try {
      Files.createDirectories(file.toAbsolutePath().getParent());
      Files.writeString(file, Json.mapper().writeValueAsString(event) + System.lineSeparator(),
          StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException e) {
      throw new UncheckedIOException("could not write audit event " + event.seq() + " to " + file, e);
    }
  }

  @Override
  public String location(OrgId orgId, String sessionId) {
    return ReportWriter.trajectoryPath(outputDir, sessionId).toString();
  }

  @Override
  public List<TrajectoryEvent> events(OrgId orgId, String sessionId) {
    Path file = ReportWriter.trajectoryPath(outputDir, sessionId);
    if (!Files.exists(file)) {
      return List.of();
    }
    try {
      List<TrajectoryEvent> out = new ArrayList<>();
      for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        if (!line.isBlank()) {
          try {
            out.add(Json.mapper().readValue(line, TrajectoryEvent.class));
          } catch (IOException cutOff) {
            // a cut-off last line
          }
        }
      }
      return out;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
