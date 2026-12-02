package org.enrollcheck.core.actors;

import akka.actor.typed.Behavior;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;
import org.enrollcheck.core.action.ActionExecutor;
import org.enrollcheck.core.action.OutboxExecutor;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.spi.EnrollCheckPlugin;

/**
 * What every session needs from outside: the Reviewer's and the Judge's LLM clients, the knowledge
 * store, settings, a clock, how to build the Judge, and the executor for approved actions. {@code
 * judgeLlm} is a separate client so the Judge's model can be configured on its own (FR-13, {@code
 * enrollcheck.judge.model}). The executor defaults to the outbox under {@code output-dir} (FR-18).
 */
public record SessionDeps(
    LlmClient llm,
    LlmClient judgeLlm,
    Function<EnrollCheckPlugin, KnowledgeStore> knowledge,
    EnrollCheckSettings settings,
    Clock clock,
    Duration workerMinBackoff,
    JudgeActor.Factory judge,
    ActionExecutor executor) {

  public SessionDeps {
    Objects.requireNonNull(llm, "llm");
    Objects.requireNonNull(judgeLlm, "judgeLlm");
    Objects.requireNonNull(knowledge, "knowledge");
    Objects.requireNonNull(settings, "settings");
    Objects.requireNonNull(clock, "clock");
    Objects.requireNonNull(workerMinBackoff, "workerMinBackoff");
    Objects.requireNonNull(judge, "judge");
    Objects.requireNonNull(executor, "executor");
  }

  /** With the outbox executor under {@code settings.outputDir()}. */
  public SessionDeps(
      LlmClient llm, LlmClient judgeLlm, Function<EnrollCheckPlugin, KnowledgeStore> knowledge,
      EnrollCheckSettings settings, Clock clock, Duration workerMinBackoff, JudgeActor.Factory judge) {
    this(llm, judgeLlm, knowledge, settings, clock, workerMinBackoff, judge,
        new OutboxExecutor(settings.outputDir().resolve("outbox")));
  }

  /** With the real, supervised Judge on {@code judgeLlm}. */
  public SessionDeps(
      LlmClient llm, LlmClient judgeLlm, Function<EnrollCheckPlugin, KnowledgeStore> knowledge,
      EnrollCheckSettings settings, Clock clock, Duration workerMinBackoff) {
    this(llm, judgeLlm, knowledge, settings, clock, workerMinBackoff,
        realJudge(judgeLlm, settings, workerMinBackoff));
  }

  /** With the real, supervised Judge on the same client as the Reviewer. */
  public SessionDeps(
      LlmClient llm, Function<EnrollCheckPlugin, KnowledgeStore> knowledge, EnrollCheckSettings settings,
      Clock clock, Duration workerMinBackoff) {
    this(llm, llm, knowledge, settings, clock, workerMinBackoff);
  }

  /** With a Judge that needs only the trajectory, such as {@link JudgeActor#stub}. */
  public SessionDeps(
      LlmClient llm, Function<EnrollCheckPlugin, KnowledgeStore> knowledge, EnrollCheckSettings settings,
      Clock clock, Duration workerMinBackoff, Function<Trajectory, Behavior<JudgeActor.Command>> judge) {
    this(llm, llm, knowledge, settings, clock, workerMinBackoff, (plugin, trajectory) -> judge.apply(trajectory));
  }

  public static JudgeActor.Factory realJudge(LlmClient judgeLlm, EnrollCheckSettings settings, Duration minBackoff) {
    return (plugin, trajectory) -> JudgeActor.supervised(plugin, judgeLlm, settings, trajectory, minBackoff);
  }
}
