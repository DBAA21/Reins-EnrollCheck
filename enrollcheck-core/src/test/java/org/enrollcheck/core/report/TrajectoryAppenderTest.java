package org.enrollcheck.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-21 still holds after the review: an appended event continues the seq and keeps every line parseable. */
class TrajectoryAppenderTest {

  @TempDir Path dir;

  @Test
  void appendsWithTheNextSeqAndTheSameSession() throws Exception {
    Path file = dir.resolve("s.jsonl");
    Files.writeString(file, "{\"sessionId\":\"s-1\",\"seq\":1,\"timestamp\":\"2026-12-03T00:00:00Z\",\"actor\":\"session\","
        + "\"eventType\":\"SESSION_STARTED\",\"payload\":{}}\n"
        + "{\"sessionId\":\"s-1\",\"seq\":7,\"timestamp\":\"2026-12-03T00:00:01Z\",\"actor\":\"session\","
        + "\"eventType\":\"SESSION_COMPLETED\",\"payload\":{}}\n");

    var e = TrajectoryAppender.append(file, "web", EventType.FINDING_DISMISSED,
        Map.of("findingId", "f1", "user", "dana", "reason", "wrong"), Clock.systemUTC());

    assertThat(e.seq()).isEqualTo(8);
    assertThat(e.sessionId()).isEqualTo("s-1");
    var lines = Files.readAllLines(file);
    assertThat(lines).hasSize(3);
    var back = Json.mapper().readValue(lines.get(2), TrajectoryEvent.class);
    assertThat(back.eventType()).isEqualTo(EventType.FINDING_DISMISSED);
    assertThat(back.payload()).containsEntry("user", "dana");
  }
}
