package org.enrollcheck.core.actors;

import akka.actor.typed.Behavior;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.spi.EnrollCheckPlugin;

/**
 * What every session needs from outside: the LLM client, the knowledge store, settings, a clock, and
 * the Judge behaviour (the M1 stub by default; the real Judge arrives in M3).
 */
public record SessionDeps(
    LlmClient llm,
    Function<EnrollCheckPlugin, KnowledgeStore> knowledge,
    EnrollCheckSettings settings,
    Clock clock,
    Duration workerMinBackoff,
    Function<Trajectory, Behavior<JudgeActor.Command>> judge) {

  public SessionDeps {
    Objects.requireNonNull(llm, "llm");
    Objects.requireNonNull(knowledge, "knowledge");
    Objects.requireNonNull(settings, "settings");
    Objects.requireNonNull(clock, "clock");
    Objects.requireNonNull(workerMinBackoff, "workerMinBackoff");
    Objects.requireNonNull(judge, "judge");
  }

  /** With the M1 stub Judge. */
  public SessionDeps(
      LlmClient llm, Function<EnrollCheckPlugin, KnowledgeStore> knowledge, EnrollCheckSettings settings,
      Clock clock, Duration workerMinBackoff) {
    this(llm, knowledge, settings, clock, workerMinBackoff, JudgeActor::stub);
  }
}
