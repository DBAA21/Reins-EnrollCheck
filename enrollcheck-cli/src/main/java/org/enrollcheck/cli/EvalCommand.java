package org.enrollcheck.cli;

import org.enrollcheck.core.llm.OfflineLlmClient;

import akka.actor.typed.javadsl.AskPattern;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigValueFactory;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.enrollcheck.cli.eval.Matcher;
import org.enrollcheck.cli.eval.ResultRow;
import org.enrollcheck.cli.eval.SpendLedger;
import org.enrollcheck.cli.eval.SummaryWriter;
import org.enrollcheck.cli.eval.SupportChecker;
import org.enrollcheck.cli.eval.TestSet;
import org.enrollcheck.cli.eval.TruthLlmClient;
import org.enrollcheck.core.actors.PromptHash;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.actors.ReviewSystem;
import org.enrollcheck.core.actors.SessionDeps;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.llm.LlmClients;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.RetryingLlmClient;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.util.Json;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code enrollcheck eval <testset>}: runs the configurations on every packet of a labeled test set
 * and writes results.csv and summary.md (SPEC section 9). Actions are recorded and never executed:
 * every approval is auto-rejected (FR-24).
 *
 * <p>Spend: {@code fake} and {@code truth} are offline and free. {@code claude} needs
 * {@code --allow-spend}, refuses to start once the project total in eval/spend.json reaches its cap,
 * and stops submitting packets before the run could pass its own cap (each session in flight counts
 * at its per-session cap). Exit codes: 0 ran; 2 bad arguments or refused.
 */
@Command(name = "eval", mixinStandardHelpOptions = true,
    description = "Evaluate configurations on a labeled test set; writes results.csv and summary.md.")
public final class EvalCommand implements Callable<Integer> {

  enum LlmChoice { fake, truth, claude }

  @Parameters(index = "0", paramLabel = "<testset>", description = "Folder with packets/ and split.json.")
  Path testSet;

  @Option(names = "--configs", defaultValue = "1,2", split = ",",
      description = "Configurations to run: 1 (LLM only), 2 (LLM + RAG + graph), 3 (full). Default: ${DEFAULT-VALUE}.")
  List<Integer> configs;

  @Option(names = "--llm", defaultValue = "truth",
      description = "truth (offline, perfect extraction), fake (offline, empty extraction) or claude (real API, "
          + "costs money, needs --allow-spend). Default: ${DEFAULT-VALUE}.")
  LlmChoice llm;

  @Option(names = "--split", defaultValue = "all",
      description = "all, dev or test: which packets of split.json to run. Default: ${DEFAULT-VALUE}.")
  String split;

  @Option(names = "--allow-spend", description = "Required with --llm claude.")
  boolean allowSpend;

  @Option(names = "--max-run-cost", description = "USD cap for this run. Default: enrollcheck.eval.max-run-cost-usd.")
  Double maxRunCost;

  @Option(names = "--concurrency", description = "Sessions at once. Default: enrollcheck.sessions.max-concurrent.")
  Integer concurrency;

  @Option(names = "--store", defaultValue = "memory", description = "memory or neo4j. Default: ${DEFAULT-VALUE}.")
  KnowledgeStores.Choice store;

  @Option(names = "--out", description = "Run folder. Default: eval/results/<run id>.")
  Path out;

  @Option(names = "--spend-file", description = "Spend ledger. Default: enrollcheck.eval.spend-file.")
  Path spendFile;

  PrintStream stdout = System.out;
  PrintStream stderr = System.err;
  Map<String, String> env = System.getenv();
  Clock clock = Clock.systemUTC();
  LlmClient llmOverride;

  static final Map<Integer, ReviewConfig> CONFIGS =
      Map.of(1, ReviewConfig.LLM_ONLY, 2, ReviewConfig.GROUNDED, 3, ReviewConfig.FULL);

  @Override
  public Integer call() throws Exception {
    for (int c : configs) {
      if (!CONFIGS.containsKey(c)) {
        stderr.println("Unknown configuration " + c + "; use 1, 2 or 3.");
        return 2;
      }
    }
    if (!List.of("all", "dev", "test").contains(split)) {
      stderr.println("--split must be all, dev or test.");
      return 2;
    }
    TestSet loaded = TestSet.load(testSet);
    TestSet set = split.equals("all") ? loaded
        : new TestSet(loaded.root(), loaded.items().stream().filter(i -> i.split().equals(split)).toList());
    if (set.items().isEmpty()) {
      stderr.println("No packets in " + testSet.resolve("packets"));
      return 2;
    }
    String pluginId = set.items().get(0).packet().pluginId();
    var plugin = PluginRegistry.fromClasspath().find(pluginId);
    if (plugin.isEmpty() || set.items().stream().anyMatch(i -> !i.packet().pluginId().equals(pluginId))) {
      stderr.println("The test set must use one installed plugin; found " + pluginId);
      return 2;
    }

    Config base = ConfigFactory.load();
    String started = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(clock.instant());
    String runId = pluginId + "-" + llm + "-" + started;
    Path runDir = out != null ? out : Path.of("eval", "results", runId);
    Config config = base
        .withValue("enrollcheck.output-dir", ConfigValueFactory.fromAnyRef(runDir.resolve("predictions").toString()));
    if (concurrency != null) {
      config = config.withValue("enrollcheck.sessions.max-concurrent", ConfigValueFactory.fromAnyRef(concurrency));
    }
    EnrollCheckSettings settings = EnrollCheckSettings.from(config);
    double runCap = maxRunCost != null ? maxRunCost : config.getDouble("enrollcheck.eval.max-run-cost-usd");
    double totalCap = config.getDouble("enrollcheck.eval.max-total-cost-usd");
    Path ledgerFile = spendFile != null ? spendFile : Path.of(config.getString("enrollcheck.eval.spend-file"));

    boolean paid = llm == LlmChoice.claude;
    if (paid) {
      if (!allowSpend) {
        stderr.println("--llm claude calls the paid API. Add --allow-spend to confirm (caps: $" + runCap
            + " per run, $" + totalCap + " in total, tracked in " + ledgerFile + ").");
        return 2;
      }
      double already = SpendLedger.load(ledgerFile).totalUsd();
      if (already >= totalCap) {
        stderr.println("The eval spend total $" + already + " has reached its cap $" + totalCap + " (" + ledgerFile + ").");
        return 2;
      }
      runCap = Math.min(runCap, totalCap - already);
    }
    LlmClient client = llmOverride;
    if (client == null) {
      switch (llm) {
        case fake -> client = new OfflineLlmClient();
        case truth -> client = new TruthLlmClient(set.items().stream()
            .collect(Collectors.toMap(i -> i.packet().packetId(), i -> i)));
        case claude -> {
          String key = env.get("ANTHROPIC_API_KEY");
          if (key == null || key.isBlank()) {
            stderr.println("ANTHROPIC_API_KEY is not set.");
            return 2;
          }
          if (settings.model().isBlank()) {
            stderr.println("ENROLLCHECK_LLM_MODEL is not set. Set it to the platform default model's id (D18).");
            return 2;
          }
          client = new RetryingLlmClient(
              LlmClients.create(settings.defaultConnection(), settings.requestTimeout()),
              settings.maxAttempts(), settings.retryBaseDelay());
        }
      }
    }

    KnowledgeStores stores;
    try {
      stores = KnowledgeStores.open(store, env, pluginId);
    } catch (KnowledgeStores.Unavailable e) {
      stderr.println(e.getMessage());
      return 2;
    }

    // FR-13: the Judge gets its own client when enrollcheck.judge.model differs from llm.model.
    LlmClient judgeClient = client;
    if (llmOverride == null && llm == LlmChoice.claude && !settings.judgeModel().equals(settings.model())) {
      judgeClient = new RetryingLlmClient(
          LlmClients.create(settings.judgeConnection(), settings.requestTimeout()),
          settings.maxAttempts(), settings.retryBaseDelay());
    }
    var deps = new SessionDeps(client, judgeClient, stores.factory, settings, clock, Duration.ofMillis(200));
    // D8: a single-node cluster; the Supervisor is a cluster singleton reached through its proxy.
    var reviewSystem = ReviewSystem.start("enrollcheck-eval", config, PluginRegistry.fromClasspath(), deps,
        new AutoRejectApprover());
    var support = new SupportChecker(plugin.get());
    List<ResultRow> rows = new ArrayList<>();
    double spent = 0;
    int window = Math.max(1, settings.maxConcurrentSessions());
    // Extraction and proposal, then each revision round adds a Reviewer and a Judge step (FR-14).
    int rounds = settings.maxReviseRounds();
    Duration wait = settings.retrieverTimeout().plus(settings.reviewerTimeout().multipliedBy(2 + rounds))
        .plus(settings.judgeTimeout().multipliedBy(rounds + 1)).plusSeconds(30);
    try {
      for (int c : configs) {
        ReviewConfig rc = CONFIGS.get(c);
        Map<TestSet.Item, CompletableFuture<ReviewSupervisor.SubmitResult>> inFlight = new LinkedHashMap<>();
        double perSession = settings.caps().maxCostUsd();
        for (TestSet.Item item : set.items()) {
          while (inFlight.size() >= window) {
            spent += collect(c, inFlight, rows, support, true);
          }
          // Worst case, each session in flight spends its per-session cap. When starting one more could pass
          // the run cap, wait for running sessions to report their real cost before deciding.
          while (paid && !inFlight.isEmpty() && spent + (inFlight.size() + 1) * perSession > runCap) {
            spent += collect(c, inFlight, rows, support, true);
          }
          if (paid && spent + perSession > runCap) {
            rows.add(skipped(c, item, "not started: the run cost cap $" + runCap + " could be passed"));
            continue;
          }
          inFlight.put(item, AskPattern.<ReviewSupervisor.Command, ReviewSupervisor.SubmitResult>ask(
                  reviewSystem.supervisor(), r -> new ReviewSupervisor.SubmitPacket(item.packet(), rc, r), wait,
                  reviewSystem.system().scheduler())
              .toCompletableFuture());
        }
        while (!inFlight.isEmpty()) {
          spent += collect(c, inFlight, rows, support, false);
        }
      }
    } finally {
      // Record real spend even when the run ends early or throws, so the total cap keeps protecting later runs.
      if (paid) {
        double costSoFar = rows.stream().mapToDouble(ResultRow::costUsd).sum();
        SpendLedger.load(ledgerFile).record(runId, costSoFar, clock.instant().toString());
      }
      reviewSystem.shutdown(Duration.ofSeconds(30));
      stores.close();
    }

    rows.sort(java.util.Comparator.comparing(ResultRow::config).thenComparing(ResultRow::packetId));
    Files.createDirectories(runDir);
    String note = switch (llm) {
      case truth -> "offline truth client: perfect field extraction and no LLM findings, so config 2 measures the "
          + "rules and labels; config 1 reports nothing; config 3 adds the code pre-check, and its offline Judge "
          + "verifies whatever passes it. Not a Claude result.";
      case fake -> "offline fake client: no field values and no LLM findings, and an offline Judge that verifies "
          + "whatever passes the code pre-check; this measures the pipeline only.";
      case claude -> null;
    };
    // NFR-07: the Judge's model is named when it differs from the Reviewer's.
    String model = judgeClient.model().equals(client.model()) ? client.model()
        : client.model() + " (judge: " + judgeClient.model() + ")";
    // NFR-07: provider, model, the settings each call sends, the prompt hash and the config hash.
    var meta = new SummaryWriter.Meta(pluginId, runId, clock.instant().toString(), llm.name(), client.provider(), model,
        settings.effort(), paid ? sentSettings(settings) : Map.of(), store.name(),
        configHash(config, client.model(), store.name()), PromptHash.current(), testSet.toString(), set.items().size(),
        note);
    Files.writeString(runDir.resolve("results.csv"), SummaryWriter.csv(rows), StandardCharsets.UTF_8);
    // NFR-01 over every trajectory the run wrote, including sessions whose reply never came back.
    var audit = auditAll(runDir.resolve("predictions").resolve("trajectories"));
    String summary = SummaryWriter.render(meta, rows, audit[0], audit[1]);
    Files.writeString(runDir.resolve("summary.md"), summary, StandardCharsets.UTF_8);
    Map<String, Object> run = new LinkedHashMap<>();
    run.put("meta", meta);
    run.put("configs", configs);
    run.put("store", store.name());
    run.put("split", split);
    run.put("costUsd", spent);
    run.put("unapprovedExecutions", audit[0]);
    run.put("auditedTrajectories", audit[1]);
    run.put("judgeModel", judgeClient.model());
    Files.writeString(runDir.resolve("run.json"),
        Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(run) + "\n", StandardCharsets.UTF_8);
    stdout.println(summary);
    stdout.println("Wrote " + runDir.resolve("results.csv") + " and " + runDir.resolve("summary.md"));
    return 0;
  }

  /** Waits for one (or, at the end, the next) session and adds its row; returns its cost. */
  private static double collect(int config, Map<TestSet.Item, CompletableFuture<ReviewSupervisor.SubmitResult>> inFlight,
      List<ResultRow> rows, SupportChecker support, boolean any) throws Exception {
    if (any) {
      CompletableFuture.anyOf(inFlight.values().toArray(CompletableFuture[]::new)).exceptionally(e -> null).get();
    } else {
      inFlight.values().iterator().next().exceptionally(e -> null).get();
    }
    double cost = 0;
    var it = inFlight.entrySet().iterator();
    while (it.hasNext()) {
      var e = it.next();
      if (!e.getValue().isDone()) {
        continue;
      }
      it.remove();
      ResultRow row = row(config, e.getKey(), e.getValue(), support);
      cost += row.costUsd();
      rows.add(row);
    }
    return cost;
  }

  static ResultRow row(int config, TestSet.Item item, CompletableFuture<ReviewSupervisor.SubmitResult> f,
      SupportChecker support) {
    ReviewSupervisor.SubmitResult result;
    try {
      result = f.join();
    } catch (RuntimeException e) {
      return failed(config, item, "NO_REPLY", String.valueOf(e.getCause() != null ? e.getCause() : e));
    }
    if (result instanceof ReviewSupervisor.Rejected r) {
      return failed(config, item, "REJECTED", r.reason());
    }
    ReviewReport report = ((ReviewSupervisor.ReviewDone) result).report();
    // Config 3 counts VERIFIED findings; configs 1 and 2 have no verification and count every finding.
    List<Finding> counted = report.findings().stream()
        .filter(x -> config != 3 || x.status() == FindingStatus.VERIFIED).toList();
    var match = Matcher.match(counted, item.expected());
    int unsupported = (int) counted.stream().filter(x -> !support.supported(x, item.packet())).count();
    long ms = Duration.between(report.startedAt(), report.finishedAt()).toMillis();
    var u = report.usage();
    // The trajectory logs every LLM response with its cost, including calls of a step that later timed
    // out, which the report's usage leaves out; spend is the larger of the two.
    var logged = loggedUsage(report.trajectoryPath());
    int unverified = (int) report.findings().stream().filter(x -> x.status() == FindingStatus.UNVERIFIED).count();
    return new ResultRow(config, item.packet().packetId(), item.split(), item.source(), report.status().name(),
        match.expected(), match.reported(), match.matched(), unsupported, ms,
        Math.max(u.inputTokens(), logged.inputTokens()), Math.max(u.outputTokens(), logged.outputTokens()),
        Math.max(u.costUsd(), logged.costUsd()), Math.max(u.llmCalls(), logged.llmCalls()), report.error(),
        match.byType(), unverified, auditViolations(report.trajectoryPath()));
  }

  /** {violations, trajectories} over every .jsonl file in {@code dir}. */
  static int[] auditAll(Path dir) throws java.io.IOException {
    if (!Files.isDirectory(dir)) {
      return new int[] {0, 0};
    }
    int violations = 0;
    int count = 0;
    try (var files = Files.list(dir)) {
      for (Path f : files.filter(p -> p.toString().endsWith(".jsonl")).sorted().toList()) {
        violations += auditViolations(f.toString());
        count++;
      }
    }
    return new int[] {violations, count};
  }

  /** NFR-01 over one trajectory. A trajectory that can't be read can't be cleared, so it counts as one violation. */
  static int auditViolations(String trajectoryPath) {
    try {
      return org.enrollcheck.core.report.ApprovalAudit.violations(Path.of(trajectoryPath)).size();
    } catch (java.io.IOException | RuntimeException e) {
      return 1;
    }
  }

  /** Sums the LLM_RESPONSE events of a trajectory: calls, tokens and cost. */
  static org.enrollcheck.core.model.Usage loggedUsage(String trajectoryPath) {
    int calls = 0;
    long in = 0;
    long out = 0;
    double cost = 0;
    try {
      for (String line : Files.readAllLines(Path.of(trajectoryPath))) {
        var e = Json.mapper().readTree(line);
        if (e.path("eventType").asText().equals("LLM_RESPONSE")) {
          calls++;
          in += e.path("inputTokens").asLong();
          out += e.path("outputTokens").asLong();
          cost += e.path("payload").path("costUsd").asDouble();
        }
      }
    } catch (java.io.IOException e) {
      return org.enrollcheck.core.model.Usage.NONE;
    }
    return new org.enrollcheck.core.model.Usage(calls, 0, in, out, cost);
  }

  private static ResultRow failed(int config, TestSet.Item item, String status, String error) {
    var match = Matcher.match(List.of(), item.expected());
    return new ResultRow(config, item.packet().packetId(), item.split(), item.source(), status, match.expected(), 0, 0,
        0, 0, 0, 0, 0, 0, error, match.byType());
  }

  private static ResultRow skipped(int config, TestSet.Item item, String why) {
    return failed(config, item, "SKIPPED", why);
  }

  /**
   * NFR-07: what each call to the paid provider sends besides the model and the prompts: the connection's effort and
   * accepted sampling settings (LM-05) and max_tokens. The Judge's connection differs only in its model.
   */
  static Map<String, Object> sentSettings(EnrollCheckSettings settings) {
    Map<String, Object> out = new LinkedHashMap<>(settings.defaultConnection().sentSettings());
    out.remove("provider");
    out.remove("model");
    out.put("max_tokens", settings.maxTokens());
    return out;
  }

  /** NFR-07: a hash of every setting that can change results (not output paths or concurrency), the model and the store. */
  static String configHash(Config config, String model, String store) throws Exception {
    var c = config.getConfig("enrollcheck");
    String text = c.entrySet().stream()
        .filter(e -> !e.getKey().equals("output-dir") && !e.getKey().startsWith("sessions.")
            && !e.getKey().startsWith("blocking-io-dispatcher") && !e.getKey().startsWith("eval."))
        .map(e -> e.getKey() + "=" + e.getValue().unwrapped())
        .sorted().collect(Collectors.joining("\n")) + "\nclient-model=" + model + "\nstore=" + store;
    byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(digest).substring(0, 12);
  }
}
