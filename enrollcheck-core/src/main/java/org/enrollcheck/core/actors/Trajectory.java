package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import java.util.Map;
import org.enrollcheck.core.model.EventType;

/** A small, immutable helper an actor uses to tell its session's TrajectoryLogger (fire-and-forget). */
public record Trajectory(ActorRef<TrajectoryLogger.Command> logger, String actor) {

  public void log(EventType type, Map<String, Object> payload) {
    logger.tell(TrajectoryLogger.Log.of(actor, type, payload));
  }

  public void llm(EventType type, Map<String, Object> payload, long latencyMs, long inputTokens, long outputTokens) {
    logger.tell(new TrajectoryLogger.Log(actor, type, payload, latencyMs, inputTokens, outputTokens));
  }

  public Trajectory as(String otherActor) {
    return new Trajectory(logger, otherActor);
  }
}
