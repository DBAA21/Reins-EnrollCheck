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
import org.enrollcheck.api.EnrollCheckPlugin;

/**
 * What every session needs from outside: the Reviewer's and the Judge's LLM clients, the knowledge
 * store, settings, a clock, how to build the Judge, and the executor for approved actions. {@code
 * judgeLlm} is a separate client so the Judge's model can be configured on its own (FR-13, {@code
 * enrollcheck.judge.model}). The executor, the audit sink and the report sink default to files under {@code
 * output-dir} (the CLI and tests); the web app passes store-backed ones (FR-18, FR-21, FR-22).
 */
public record SessionDeps(
    LlmClient llm,
    LlmClient judgeLlm,
    Function<EnrollCheckPlugin, KnowledgeStore> knowledge,
    EnrollCheckSettings settings,
    Clock clock,
    Duration workerMinBackoff,
    JudgeActor.Factory judge,
    ActionExecutor executor,
    org.enrollcheck.core.store.AuditSink audit,
    org.enrollcheck.core.store.ReportSink reports) {

  public SessionDeps {
    Objects.requireNonNull(llm, "llm");
    Objects.requireNonNull(judgeLlm, "judgeLlm");
    Objects.requireNonNull(knowledge, "knowledge");
    Objects.requireNonNull(settings, "settings");
    Objects.requireNonNull(clock, "clock");
    Objects.requireNonNull(workerMinBackoff, "workerMinBackoff");
    Objects.requireNonNull(judge, "judge");
    Objects.requireNonNull(executor, "executor");
    Objects.requireNonNull(audit, "audit");
    Objects.requireNonNull(reports, "reports");
  }

  /** With the JSONL audit log and report.json under {@code settings.outputDir()}. */
  public SessionDeps(
      LlmClient llm, LlmClient judgeLlm, Function<EnrollCheckPlugin, KnowledgeStore> knowledge,
      EnrollCheckSettings settings, Clock clock, Duration workerMinBackoff, JudgeActor.Factory judge,
      ActionExecutor executor) {
    this(llm, judgeLlm, knowledge, settings, clock, workerMinBackoff, judge, executor,
        new org.enrollcheck.core.report.JsonlAuditSink(settings.outputDir()),
        (orgId, report) -> org.enrollcheck.core.report.ReportWriter.write(settings.outputDir(), report).toString());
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

  /**
   * The same dependencies with other Reviewer and Judge clients (LM-03: an organization's own connections), and the
   * real, supervised Judge on the Judge client.
   */
  public SessionDeps withModels(LlmClient reviewer, LlmClient judgeClient) {
    return new SessionDeps(reviewer, judgeClient, knowledge, settings, clock, workerMinBackoff,
        realJudge(judgeClient, settings, workerMinBackoff), executor, audit, reports);
  }

  public static JudgeActor.Factory realJudge(LlmClient judgeLlm, EnrollCheckSettings settings, Duration minBackoff) {
    return (plugin, trajectory) -> JudgeActor.supervised(plugin, judgeLlm, settings, trajectory, minBackoff);
  }
}
