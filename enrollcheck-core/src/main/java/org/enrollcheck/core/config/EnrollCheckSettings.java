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
    Duration executionTimeout,
    org.enrollcheck.core.llm.ModelConnection defaultConnection,
    Duration approvalRetryDelay,
    Duration decisionTimeout,
    int executorMaxAttempts) {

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
        c.getString("judge.model").isBlank() ? llm.getString("model") : c.getString("judge.model"),
        c.getInt("judge.max-revise-rounds"),
        new org.enrollcheck.core.approval.ApprovalTiming(c.getDuration("approval.remind-every"),
            c.getInt("approval.max-reminders"), c.getDuration("approval.escalate-after")),
        c.getDuration("timeouts.execution"),
        connection(llm),
        c.getDuration("approval.retry-delay"),
        c.getDuration("timeouts.decision"),
        c.getInt("approval.executor-max-attempts"));
  }

  /** LM-02, LM-05: the platform default model connection, from the llm block (filled from environment variables). */
  private static org.enrollcheck.core.llm.ModelConnection connection(Config llm) {
    java.util.Map<String, Double> sampling = new java.util.LinkedHashMap<>();
    for (String[] k : new String[][] {{"temperature", "temperature"}, {"top-p", "top_p"}, {"top-k", "top_k"}}) {
      String v = llm.getString(k[0]).strip();
      if (!v.isEmpty()) {
        sampling.put(k[1], Double.parseDouble(v));
      }
    }
    java.util.Set<String> accepted = new java.util.LinkedHashSet<>();
    for (String s : llm.getString("accepted-sampling").split(",")) {
      if (!s.isBlank()) {
        accepted.add(s.strip());
      }
    }
    return new org.enrollcheck.core.llm.ModelConnection(llm.getString("provider").strip(), llm.getString("model"),
        llm.getString("effort"), sampling, new org.enrollcheck.core.llm.ModelConnection.Capabilities(true, true,
            accepted));
  }

  /** The Judge's connection: the default connection with the Judge's model (FR-13). */
  public org.enrollcheck.core.llm.ModelConnection judgeConnection() {
    return defaultConnection.withModel(judgeModel);
  }
}
