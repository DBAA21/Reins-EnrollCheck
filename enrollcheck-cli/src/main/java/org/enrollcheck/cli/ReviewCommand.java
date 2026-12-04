package org.enrollcheck.cli;

import org.enrollcheck.core.llm.OfflineLlmClient;

import akka.actor.typed.javadsl.AskPattern;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.cli.html.ReportHtmlWriter;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.actors.ReviewSystem;
import org.enrollcheck.core.actors.SessionDeps;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.llm.LlmClients;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.RetryingLlmClient;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.packet.ManifestLoader;
import org.enrollcheck.core.packet.PacketValidationException;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.report.MarkdownSummary;
import org.enrollcheck.core.report.ReportWriter;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code enrollcheck review <packet-dir>}: loads and validates the packet (before any LLM call),
 * runs one session, asks for approval at the console, prints a Markdown summary and writes the report page.
 *
 * <p>Exit codes: 0 completed; 1 failed or over budget; 2 invalid packet or unknown plugin.
 */
@Command(name = "review", mixinStandardHelpOptions = true, description = "Review one packet folder.")
public final class ReviewCommand implements Callable<Integer> {

  enum LlmChoice { fake, claude }

  enum ApproverChoice { console, auto_reject }

  /** SPEC section 9: config 1, 2 or 3. */
  enum ConfigChoice {
    llm_only(org.enrollcheck.core.model.ReviewConfig.LLM_ONLY),
    grounded(org.enrollcheck.core.model.ReviewConfig.GROUNDED),
    full(org.enrollcheck.core.model.ReviewConfig.FULL);

    final org.enrollcheck.core.model.ReviewConfig value;

    ConfigChoice(org.enrollcheck.core.model.ReviewConfig value) {
      this.value = value;
    }
  }


  @Parameters(index = "0", paramLabel = "<packet-dir>", description = "Folder with manifest.json and the documents.")
  Path packetDir;

  @Option(names = "--llm", defaultValue = "claude",
      description = "claude (real API, needs ANTHROPIC_API_KEY) or fake (offline, no key). Default: ${DEFAULT-VALUE}.")
  LlmChoice llm;

  @Option(names = "--approver", defaultValue = "console",
      description = "console (ask here) or auto_reject (never execute). Default: ${DEFAULT-VALUE}.")
  ApproverChoice approver;

  @Option(names = "--out", description = "Where reports/ and trajectories/ go. Default: enrollcheck.output-dir.")
  Path out;

  @Option(names = "--config", defaultValue = "full",
      description = "llm_only (config 1), grounded (config 2) or full (config 3). Default: ${DEFAULT-VALUE}.")
  ConfigChoice reviewConfig;

  @Option(names = "--store", defaultValue = "memory",
      description = "memory (no database) or neo4j (needs NEO4J_* and a prior `ingest`). Default: ${DEFAULT-VALUE}.")
  KnowledgeStores.Choice store;

  java.util.Map<String, String> env = System.getenv();

  PrintStream stdout = System.out;
  PrintStream stderr = System.err;
  BufferedReader stdin = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
  LlmClient llmOverride;

  /** Writes the report page (D6). A failure here is printed and never changes the exit code. */
  interface PageWriter {
    Path write(ReviewReport report, Path outputDir) throws Exception;
  }

  PageWriter pageWriter;

  @Override
  public Integer call() throws Exception {
    Config config = ConfigFactory.load();
    if (out != null) {
      config = config.withValue("enrollcheck.output-dir", ConfigValueFactory.fromAnyRef(out.toString()));
    }
    EnrollCheckSettings settings = EnrollCheckSettings.from(config);

    var packet = loadPacket();
    if (packet == null) {
      return 2;
    }

    LlmClient client = llmOverride != null ? llmOverride : switch (llm) {
      case fake -> new OfflineLlmClient();
      case claude -> {
        String key = System.getenv("ANTHROPIC_API_KEY");
        if (key == null || key.isBlank()) {
          stderr.println("ANTHROPIC_API_KEY is not set. Set it in the environment, or use --llm fake.");
          yield null;
        }
        if (settings.model().isBlank()) {
          stderr.println("ENROLLCHECK_LLM_MODEL is not set. Set it to the platform default model's id (D18), "
              + "or use --llm fake.");
          yield null;
        }
        yield new RetryingLlmClient(
            LlmClients.create(settings.defaultConnection(), settings.requestTimeout()),
            settings.maxAttempts(), settings.retryBaseDelay());
      }
    };
    if (client == null) {
      return 2;
    }

    Approver chosen;
    ConsoleApprover console = null;
    if (approver == ApproverChoice.console) {
      console = new ConsoleApprover(stdin, stdout, System.getProperty("user.name", "reviewer"));
      chosen = console;
    } else {
      chosen = new AutoRejectApprover();
    }

    var registry = PluginRegistry.fromClasspath();
    KnowledgeStores stores;
    try {
      stores = KnowledgeStores.open(store, env, packet.pluginId());
    } catch (KnowledgeStores.Unavailable e) {
      stderr.println(e.getMessage());
      return 2;
    }
    var knowledge = stores.factory;
    var deps = new SessionDeps(client, judgeClient(client, settings), knowledge, settings, Clock.systemUTC(),
        Duration.ofMillis(200));
    // One approval wait per action type the plugin can propose (the session asks for them in turn).
    int approvals = registry.find(packet.pluginId()).map(p -> p.actionsRequiringApproval().size()).orElse(0);
    // D8: a single-node cluster; the Supervisor is a cluster singleton reached through its proxy.
    var reviewSystem = ReviewSystem.start("enrollcheck", config, registry, deps, chosen);
    try {
      // Extraction and proposal, the revision rounds (FR-14), then one approval wait per action type.
      int rounds = settings.maxReviseRounds();
      Duration wait = settings.retrieverTimeout().plus(settings.reviewerTimeout().multipliedBy(2 + rounds))
          .plus(settings.judgeTimeout().multipliedBy(rounds + 1))
          .plus(settings.approvalTimeout().plus(settings.executionTimeout()).multipliedBy(Math.max(1, approvals)))
          .plusSeconds(30);
      ReviewSupervisor.SubmitResult result = AskPattern.<ReviewSupervisor.Command, ReviewSupervisor.SubmitResult>ask(
              reviewSystem.supervisor(), replyTo -> new ReviewSupervisor.SubmitPacket(packet, reviewConfig.value, replyTo),
              wait, reviewSystem.system().scheduler())
          .toCompletableFuture().get(wait.toMillis() + 5_000, TimeUnit.MILLISECONDS);
      return switch (result) {
        case ReviewSupervisor.Rejected r -> {
          stderr.println("Review rejected: " + r.reason());
          yield 2;
        }
        case ReviewSupervisor.ReviewDone d -> print(d.report(), settings, registry);
      };
    } finally {
      if (console != null) {
        console.close();
      }
      reviewSystem.shutdown(Duration.ofSeconds(30));
      stores.close();
    }
  }

  /** FR-13: the Judge gets its own client when enrollcheck.judge.model differs from llm.model. */
  private LlmClient judgeClient(LlmClient reviewer, EnrollCheckSettings settings) {
    if (llmOverride != null || llm != LlmChoice.claude || settings.judgeModel().equals(settings.model())) {
      return reviewer;
    }
    return new RetryingLlmClient(
        LlmClients.create(settings.judgeConnection(), settings.requestTimeout()),
        settings.maxAttempts(), settings.retryBaseDelay());
  }

  private org.enrollcheck.api.model.Packet loadPacket() {
    try {
      return new ManifestLoader().load(packetDir);
    } catch (PacketValidationException e) {
      stderr.println("The packet can't be reviewed:");
      e.problems().forEach(p -> stderr.println("  - " + p));
      return null;
    }
  }

  private int print(ReviewReport report, EnrollCheckSettings settings, PluginRegistry registry) {
    Path file = ReportWriter.reportPath(settings.outputDir(), report.sessionId());
    stdout.println(MarkdownSummary.render(report, file.toString()));
    PageWriter pages = pageWriter != null ? pageWriter
        : new ReportHtmlWriter(registry, java.time.ZoneId.systemDefault())::write;
    try {
      stdout.println("Report page: " + pages.write(report, settings.outputDir()));
    } catch (Exception e) {
      // report.json is the session's result (FR-22); the page is a view of it.
      stderr.println("Couldn't write the report page: " + e.getMessage());
    }
    return report.status() == SessionStatus.COMPLETED ? 0 : 1;
  }
}
