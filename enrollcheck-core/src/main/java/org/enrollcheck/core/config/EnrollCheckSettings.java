package org.enrollcheck.core.config;

import com.typesafe.config.Config;
import java.nio.file.Path;
import java.time.Duration;
import org.enrollcheck.core.llm.Pricing;
import org.enrollcheck.core.model.Budget;

/** Typed view of the {@code enrollcheck} config block (reference.conf). */
public record EnrollCheckSettings(
    String model,
    String effort,
    int maxTokens,
    int maxAttempts,
    Duration requestTimeout,
    Duration retryBaseDelay,
    Pricing pricing,
    Budget caps,
    Duration retrieverTimeout,
    Duration reviewerTimeout,
    Duration judgeTimeout,
    Duration approvalTimeout,
    Path outputDir,
    int maxConcurrentSessions,
    String judgeModel,
    int maxReviseRounds,
    org.enrollcheck.core.approval.ApprovalTiming approvalTiming,
    Duration executionTimeout) {

  public static final String BLOCKING_DISPATCHER = "enrollcheck.blocking-io-dispatcher";

  public static EnrollCheckSettings from(Config root) {
    Config c = root.getConfig("enrollcheck");
    Config llm = c.getConfig("llm");
    return new EnrollCheckSettings(
        llm.getString("model"),
        llm.getString("effort"),
        llm.getInt("max-tokens"),
        llm.getInt("max-attempts"),
        llm.getDuration("request-timeout"),
        llm.getDuration("retry-base-delay"),
        new Pricing(
            llm.getDouble("pricing.input"), llm.getDouble("pricing.output"), llm.getDouble("pricing.cache-read")),
        new Budget(c.getInt("caps.llm-calls"), c.getInt("caps.tool-steps"), c.getDouble("caps.cost-usd")),
        c.getDuration("timeouts.retriever"),
        c.getDuration("timeouts.reviewer"),
        c.getDuration("timeouts.judge"),
        c.getDuration("timeouts.approval"),
        Path.of(c.getString("output-dir")),
        c.getInt("sessions.max-concurrent"),
        c.getString("judge.model"),
        c.getInt("judge.max-revise-rounds"),
        new org.enrollcheck.core.approval.ApprovalTiming(c.getDuration("approval.remind-every"),
            c.getInt("approval.max-reminders"), c.getDuration("approval.escalate-after")),
        c.getDuration("timeouts.execution"));
  }
}
