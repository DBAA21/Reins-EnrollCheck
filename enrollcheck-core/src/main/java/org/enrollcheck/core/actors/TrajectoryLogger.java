package org.enrollcheck.core.actors;

import akka.Done;
import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.pattern.StatusReply;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.store.AuditSink;
import org.enrollcheck.core.store.OrgId;

/**
 * Appends one session's events to its audit log through an {@link AuditSink}, assigning a strictly increasing {@code
 * seq} (FR-20, FR-21). Others only tell it; it replies only to {@link Flush}, with an error if any event could not be
 * written, so the session can't report success over a broken audit log. Spawn it on the blocking dispatcher: the sink
 * blocks (DS-04).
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

  /** Replies once every earlier Log is written: success, or an error when any of them failed. */
  public record Flush(ActorRef<StatusReply<Done>> replyTo) implements Command {}

  /** A JSONL file for one session (tests and tools without organizations). */
  public static Behavior<Command> create(String sessionId, Path file, Clock clock) {
    return create(sessionId, file, clock, null);
  }

  public static Behavior<Command> create(String sessionId, Path file, Clock clock, ActorRef<TrajectoryEvent> progress) {
    return create(OrgId.DEVELOPER, sessionId, new SingleFileSink(file), clock, progress);
  }

  /** {@code progress}, if not null, is told each event after it is written (fire-and-forget, UI-04). */
  public static Behavior<Command> create(OrgId orgId, String sessionId, AuditSink sink, Clock clock,
      ActorRef<TrajectoryEvent> progress) {
    return Behaviors.setup(ctx -> new TrajectoryLogger(ctx, orgId, sessionId, sink, clock, progress));
  }

  private final OrgId orgId;
  private final String sessionId;
  private final AuditSink sink;
  private final Clock clock;
  private final ActorRef<TrajectoryEvent> progress;
  private long seq;
  private String failure;

  private TrajectoryLogger(ActorContext<Command> ctx, OrgId orgId, String sessionId, AuditSink sink, Clock clock,
      ActorRef<TrajectoryEvent> progress) {
    super(ctx);
    this.orgId = orgId;
    this.progress = progress;
    this.sessionId = sessionId;
    this.sink = sink;
    this.clock = clock;
  }

  @Override
  public Receive<Command> createReceive() {
    return newReceiveBuilder()
        .onMessage(Log.class, this::onLog)
        .onMessage(Flush.class, this::onFlush)
        .build();
  }

  private Behavior<Command> onLog(Log log) {
    var event = new TrajectoryEvent(
        sessionId, ++seq, clock.instant(), log.actor(), log.type(), log.payload(),
        log.latencyMs(), log.inputTokens(), log.outputTokens());
    try {
      sink.append(orgId, event);
    } catch (RuntimeException e) {
      // Nothing about the event itself goes to the server log (it may hold document text, DR-07).
      getContext().getLog().error("could not write audit event {} of session {}: {}", event.seq(), sessionId,
          e.getClass().getSimpleName());
      if (failure == null) {
        failure = "The audit log could not be written (event " + event.seq() + ").";
      }
    }
    if (progress != null) {
      progress.tell(event);
    }
    return this;
  }

  private Behavior<Command> onFlush(Flush flush) {
    flush.replyTo().tell(failure == null ? StatusReply.ack() : StatusReply.error(failure));
    return this;
  }

  /** One fixed file, for callers that name the file themselves. */
  private record SingleFileSink(Path file) implements AuditSink {
    @Override
    public void append(OrgId orgId, TrajectoryEvent event) {
      try {
        java.nio.file.Files.createDirectories(file.toAbsolutePath().getParent());
        java.nio.file.Files.writeString(file,
            org.enrollcheck.core.util.Json.mapper().writeValueAsString(event) + System.lineSeparator(),
            java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
            java.nio.file.StandardOpenOption.APPEND);
      } catch (java.io.IOException e) {
        throw new java.io.UncheckedIOException(e);
      }
    }

    @Override
    public String location(OrgId orgId, String sessionId) {
      return file.toString();
    }

    @Override
    public java.util.List<TrajectoryEvent> events(OrgId orgId, String sessionId) {
      throw new UnsupportedOperationException();
    }
  }
}
