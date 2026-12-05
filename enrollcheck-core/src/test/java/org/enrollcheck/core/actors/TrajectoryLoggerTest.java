package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import akka.Done;
import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.typed.DispatcherSelector;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-21: append-only JSONL per session; seq strictly increases; every line parses. */
class TrajectoryLoggerTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path dir;

  @Test
  void writesOneParseableLinePerEventWithIncreasingSeq() throws Exception {
    Path file = dir.resolve("trajectories/s-1.jsonl");
    var logger = testKit.spawn(
        TrajectoryLogger.create("s-1", file, Clock.systemUTC()), "t",
        DispatcherSelector.fromConfig(EnrollCheckSettings.BLOCKING_DISPATCHER));

    logger.tell(TrajectoryLogger.Log.of("session", EventType.SESSION_STARTED, Map.of("packetId", "p")));
    for (int i = 0; i < 20; i++) {
      logger.tell(new TrajectoryLogger.Log("reviewer", EventType.LLM_REQUEST, Map.of("i", i), 12L, 100L, 50L));
    }
    logger.tell(TrajectoryLogger.Log.of("session", EventType.SESSION_COMPLETED, Map.of()));
    var probe = testKit.<akka.pattern.StatusReply<Done>>createTestProbe();
    logger.tell(new TrajectoryLogger.Flush(probe.getRef()));
    assertThat(probe.receiveMessage().isSuccess()).isTrue();

    List<String> lines = Files.readAllLines(file);
    assertThat(lines).hasSize(22);
    long prev = 0;
    for (String line : lines) {
      TrajectoryEvent e = Json.mapper().readValue(line, TrajectoryEvent.class);
      assertThat(e.sessionId()).isEqualTo("s-1");
      assertThat(e.seq()).isGreaterThan(prev);
      prev = e.seq();
    }
    TrajectoryEvent llm = Json.mapper().readValue(lines.get(1), TrajectoryEvent.class);
    assertThat(llm.latencyMs()).isEqualTo(12L);
    assertThat(llm.inputTokens()).isEqualTo(100L);
    assertThat(Json.mapper().readValue(lines.get(0), TrajectoryEvent.class).latencyMs()).isNull();
  }

  /** UI-04: a progress listener is told each event after it is written, in order. */
  @Test
  void aProgressListenerGetsEveryEventAfterItIsWritten() throws Exception {
    Path file = dir.resolve("trajectories/s-2.jsonl");
    var progress = testKit.<TrajectoryEvent>createTestProbe();
    var logger = testKit.spawn(TrajectoryLogger.create("s-2", file, Clock.systemUTC(), progress.getRef()), "t2",
        DispatcherSelector.fromConfig(EnrollCheckSettings.BLOCKING_DISPATCHER));

    logger.tell(TrajectoryLogger.Log.of("session", EventType.SESSION_STARTED, Map.of("packetId", "p")));
    logger.tell(TrajectoryLogger.Log.of("session", EventType.SESSION_COMPLETED, Map.of()));

    var first = progress.receiveMessage();
    assertThat(first.eventType()).isEqualTo(EventType.SESSION_STARTED);
    assertThat(Files.readAllLines(file)).isNotEmpty();
    assertThat(progress.receiveMessage().seq()).isGreaterThan(first.seq());
  }
}
