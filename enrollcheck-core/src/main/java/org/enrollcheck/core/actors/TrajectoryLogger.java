package org.enrollcheck.core.actors;

import akka.Done;
import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.PostStop;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.util.Json;

/**
 * Appends one session's events to an append-only JSONL file, assigning a strictly increasing
 * {@code seq} (FR-20, FR-21). Others only tell it; it never replies except to {@link Flush}. Spawn it
 * on the blocking dispatcher: it writes files.
 */
public final class TrajectoryLogger extends AbstractBehavior<TrajectoryLogger.Command> {

  public sealed interface Command {}

  /** One event. {@code latencyMs} and token counts are null except for LLM events. */
  public record Log(
      String actor, EventType type, Map<String, Object> payload, Long latencyMs, Long inputTokens, Long outputTokens)
      implements Command {
    public Log {
      payload = Map.copyOf(payload);
    }

    public static Log of(String actor, EventType type, Map<String, Object> payload) {
      return new Log(actor, type, payload, null, null, null);
    }
  }

  /** Replies once every earlier Log is on disk. */
  public record Flush(ActorRef<Done> replyTo) implements Command {}

  public static Behavior<Command> create(String sessionId, Path file, Clock clock) {
    return create(sessionId, file, clock, null);
  }

  /** {@code progress}, if not null, is told each event after it is written (fire-and-forget, UI-04). */
  public static Behavior<Command> create(String sessionId, Path file, Clock clock, ActorRef<TrajectoryEvent> progress) {
    return Behaviors.setup(ctx -> new TrajectoryLogger(ctx, sessionId, file, clock, progress));
  }

  private final String sessionId;
  private final Path file;
  private final Clock clock;
  private final ActorRef<TrajectoryEvent> progress;
  private BufferedWriter writer;
  private long seq;

  private TrajectoryLogger(ActorContext<Command> ctx, String sessionId, Path file, Clock clock,
      ActorRef<TrajectoryEvent> progress) {
    super(ctx);
    this.progress = progress;
    this.sessionId = sessionId;
    this.file = file;
    this.clock = clock;
    try {
      Files.createDirectories(file.toAbsolutePath().getParent());
      this.writer = Files.newBufferedWriter(
          file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException e) {
      ctx.getLog().error("cannot open trajectory file {}; events will only be logged", file, e);
    }
  }

  @Override
  public Receive<Command> createReceive() {
    return newReceiveBuilder()
        .onMessage(Log.class, this::onLog)
        .onMessage(Flush.class, this::onFlush)
        .onSignal(PostStop.class, s -> close())
        .build();
  }

  private Behavior<Command> onLog(Log log) {
    var event = new TrajectoryEvent(
        sessionId, ++seq, clock.instant(), log.actor(), log.type(), log.payload(),
        log.latencyMs(), log.inputTokens(), log.outputTokens());
    try {
      String line = Json.mapper().writeValueAsString(event);
      if (writer != null) {
        writer.write(line);
        writer.newLine();
        writer.flush();
      } else {
        getContext().getLog().info("trajectory {}", line);
      }
    } catch (IOException e) {
      getContext().getLog().error("could not write trajectory event {} to {}", event.seq(), file, e);
    }
    if (progress != null) {
      progress.tell(event);
    }
    return this;
  }

  private Behavior<Command> onFlush(Flush flush) {
    flush.replyTo().tell(Done.getInstance());
    return this;
  }

  private Behavior<Command> close() {
    if (writer != null) {
      try {
        writer.close();
      } catch (IOException e) {
        getContext().getLog().warn("could not close trajectory file {}", file, e);
      }
    }
    return this;
  }
}
