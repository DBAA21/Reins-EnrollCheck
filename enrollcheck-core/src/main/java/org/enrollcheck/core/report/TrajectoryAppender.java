package org.enrollcheck.core.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.util.Json;

/**
 * Adds an event to a finished session's trajectory: a person's later decision on its report (dismissing or
 * reviewing a finding, revealing a value), so the audit log stays the one record of the packet (UI-07, FR-28,
 * FR-30). Only for sessions whose TrajectoryLogger has stopped; it keeps the file append-only, with the next seq.
 * Callers must not use it on an actor thread (it does file I/O).
 */
public final class TrajectoryAppender {

  private static final Map<Path, Object> LOCKS = new ConcurrentHashMap<>();

  private TrajectoryAppender() {}

  public static TrajectoryEvent append(Path file, String actor, EventType type, Map<String, Object> payload, Clock clock)
      throws IOException {
    synchronized (LOCKS.computeIfAbsent(file.toAbsolutePath().normalize(), k -> new Object())) {
      List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
      long seq = 0;
      String sessionId = null;
      for (int i = lines.size() - 1; i >= 0 && sessionId == null; i--) {
        try {
          var last = Json.mapper().readTree(lines.get(i));
          seq = last.path("seq").asLong();
          sessionId = last.path("sessionId").asText(null);
        } catch (IOException e) {
          // a cut-off last line: look at the one before
        }
      }
      if (sessionId == null) {
        throw new IOException("no readable event in " + file);
      }
      var event = new TrajectoryEvent(sessionId, seq + 1, clock.instant(), actor, type, payload, null, null, null);
      Files.writeString(file, Json.mapper().writeValueAsString(event) + System.lineSeparator(), StandardCharsets.UTF_8,
          StandardOpenOption.APPEND);
      return event;
    }
  }
}
