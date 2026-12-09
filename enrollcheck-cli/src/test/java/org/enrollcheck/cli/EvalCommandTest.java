package org.enrollcheck.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.cli.eval.SpendLedger;
import org.enrollcheck.core.llm.ContentBlock;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.StopReason;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/** {@code enrollcheck eval} end to end on a small copy of the daycare test set, offline. */
class EvalCommandTest {

  static final Path DAYCARE = Path.of("..", "plugin-daycare-ma", "testset");

  @TempDir Path tmp;
  Path set;

  /** dc-g01 (clean), dc-g04 (exam missing), dc-h04 (semantic), dc-g10, dc-g14; g01 is dev. */
  @BeforeEach
  void copySet() throws Exception {
    set = tmp.resolve("set");
    for (String id : List.of("dc-g01", "dc-g04", "dc-g10", "dc-g14", "dc-h04")) {
      Path to = set.resolve("packets").resolve(id);
      Files.createDirectories(to);
      try (var files = Files.list(DAYCARE.resolve("packets").resolve(id))) {
        for (Path f : files.toList()) {
          Files.copy(f, to.resolve(f.getFileName()));
        }
      }
    }
    Files.writeString(set.resolve("split.json"),
        "{\"dev\":[\"dc-g01\"],\"test\":[\"dc-g04\",\"dc-g10\",\"dc-g14\",\"dc-h04\"]}");
  }

  record Run(int exit, String out, String err) {}

  Run run(LlmClient override, String... args) {
    var cmd = new EvalCommand();
    var o = new ByteArrayOutputStream();
    var e = new ByteArrayOutputStream();
    cmd.stdout = new PrintStream(o, true, StandardCharsets.UTF_8);
    cmd.stderr = new PrintStream(e, true, StandardCharsets.UTF_8);
    cmd.llmOverride = override;
    int exit = new CommandLine(cmd).execute(args);
    return new Run(exit, o.toString(StandardCharsets.UTF_8), e.toString(StandardCharsets.UTF_8));
  }

  /** M3 criterion: all three configs run on daycare-ma; config 3 goes through the pre-check, Judge and approval. */
  @Test
  void threeConfigsRunOnTheDaycareSetWithTheTruthClient() throws Exception {
    Path out = tmp.resolve("run3");
    var r = run(null, set.toString(), "--configs", "1,2,3", "--llm", "truth", "--out", out.toString());
    assertThat(r.exit()).as(r.err()).isZero();

    var csv = Files.readAllLines(out.resolve("results.csv"));
    assertThat(csv).hasSize(1 + 3 * 5);
    assertThat(csv).filteredOn(l -> l.startsWith("3,")).hasSize(5)
        .allSatisfy(l -> assertThat(l).contains(",COMPLETED,"));
    assertThat(csv).anySatisfy(l -> assertThat(l).startsWith("3,dc-g04,test,generated,COMPLETED,1,1,1,0,"));

    String summary = Files.readString(out.resolve("summary.md"));
    assertThat(summary)
        .contains("| 3 · Full system | 4 | 0 | 4 | 3 | 3 | 1.00 | 0.75 | 0.00 |")
        .contains("Unapproved executions (NFR-01, audit of every trajectory): 0");
    // Config 3 sessions went through the Judge; eval rejects every action, so nothing reached the outbox.
    var trajectories = Files.list(out.resolve("predictions").resolve("trajectories")).toList();
    assertThat(trajectories).hasSize(15);
    long judged = trajectories.stream().filter(t -> {
      try {
        return Files.readString(t).contains("\"eventType\":\"VERDICT\"");
      } catch (java.io.IOException e) {
        throw new java.io.UncheckedIOException(e);
      }
    }).count();
    // Config 3 judged the 3 packets with findings; dc-g01 is clean and the rules find nothing in dc-h04.
    assertThat(judged).isEqualTo(3);
    assertThat(summary).contains("audit of every trajectory): 0 in 15 trajectories");
    var runJson = org.enrollcheck.core.util.Json.mapper().readTree(out.resolve("run.json").toFile());
    assertThat(runJson.path("auditedTrajectories").asInt()).isEqualTo(15);
    assertThat(runJson.path("unapprovedExecutions").asInt()).isZero();
    assertThat(runJson.path("judgeModel").asText()).isEqualTo("offline-truth");
    assertThat(out.resolve("predictions").resolve("outbox")).doesNotExist();
  }

  /** NFR-01: the eval audit reads every trajectory file, so a planted unapproved execution is counted. */
  @Test
  void theAuditCountsAnUnapprovedExecutionInAnyTrajectory() throws Exception {
    Path dir = tmp.resolve("trajectories");
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("clean.jsonl"), """
        {"sessionId":"s1","seq":1,"timestamp":"2026-12-02T00:00:00Z","actor":"approval","eventType":"APPROVAL_DECIDED","payload":{"actionId":"a1","outcome":"APPROVED"}}
        {"sessionId":"s1","seq":2,"timestamp":"2026-12-02T00:00:01Z","actor":"executor","eventType":"ACTION_EXECUTED","payload":{"actionId":"a1"}}
        """);
    Files.writeString(dir.resolve("bad.jsonl"), """
        {"sessionId":"s2","seq":1,"timestamp":"2026-12-02T00:00:00Z","actor":"executor","eventType":"ACTION_EXECUTED","payload":{"actionId":"a1"}}
        """);
    Files.writeString(dir.resolve("notes.txt"), "not a trajectory");

    assertThat(EvalCommand.auditAll(dir)).containsExactly(1, 2);
  }

  @Test
  void truthRunWritesResultsAndSummaryForBothConfigs() throws Exception {
    Path out = tmp.resolve("run");
    var r = run(null, set.toString(), "--configs", "1,2", "--llm", "truth", "--out", out.toString());
    assertThat(r.exit()).as(r.err()).isZero();

    var csv = Files.readAllLines(out.resolve("results.csv"));
    assertThat(csv).hasSize(1 + 2 * 5);
    assertThat(csv.get(0)).startsWith("config,packetId,split");
    assertThat(csv).anySatisfy(l -> assertThat(l).startsWith("2,dc-g04,test,generated,COMPLETED,1,1,1,0,"));
    assertThat(csv).anySatisfy(l -> assertThat(l).startsWith("2,dc-h04,test,hand-written,COMPLETED,1,0,0,0,"));
    assertThat(csv).anySatisfy(l -> assertThat(l).startsWith("1,dc-g04,test,generated,COMPLETED,1,0,0,0,"));

    String summary = Files.readString(out.resolve("summary.md"));
    assertThat(summary).contains("# Evaluation: daycare-ma").contains("## Headline: test split (4 packets)")
        .contains("| 2 · LLM + RAG + graph | 4 | 0 | 4 | 3 | 3 | 1.00 | 0.75 | 0.00 |")
        .contains("## Dev split (1 packets").contains("offline truth client");
    assertThat(out.resolve("predictions").resolve("reports")).isDirectory();
    var meta = Json.mapper().readTree(out.resolve("run.json").toFile());
    assertThat(meta.at("/meta/configHash").asText()).hasSize(12);
    // NFR-07: provider, model, settings, prompt hash and config hash per run; the offline client sends nothing.
    assertThat(meta.at("/meta/provider").asText()).isEqualTo("offline");
    assertThat(meta.at("/meta/model").asText()).isEqualTo("offline-truth");
    assertThat(meta.at("/meta/settings").isObject()).isTrue();
    assertThat(meta.at("/meta/settings").size()).isZero();
    assertThat(meta.at("/meta/promptHash").asText()).isEqualTo(org.enrollcheck.core.actors.PromptHash.current())
        .hasSize(12);
    assertThat(summary).contains("provider `offline`, model `offline-truth`")
        .contains("prompt hash: `" + org.enrollcheck.core.actors.PromptHash.current() + "`")
        .contains("Settings sent per call: none (offline client)");
  }

  @Test
  void splitDevRunsOnlyTheDevPackets() throws Exception {
    Path out = tmp.resolve("dev");
    var r = run(null, set.toString(), "--configs", "2", "--llm", "truth", "--split", "dev", "--out", out.toString());
    assertThat(r.exit()).as(r.err()).isZero();
    assertThat(Files.readAllLines(out.resolve("results.csv"))).hasSize(2)
        .anySatisfy(l -> assertThat(l).startsWith("2,dc-g01,dev,"));
  }

  @Test
  void claudeNeedsAllowSpend() {
    var r = run(null, set.toString(), "--llm", "claude", "--out", tmp.resolve("x").toString());
    assertThat(r.exit()).isEqualTo(2);
    assertThat(r.err()).contains("--allow-spend");
    assertThat(tmp.resolve("x")).doesNotExist();
  }

  @Test
  void aSpentLedgerRefusesToStart() throws Exception {
    Path ledger = tmp.resolve("spend.json");
    SpendLedger.load(ledger).record("old", 60.0, "t");
    var r = run(null, set.toString(), "--llm", "claude", "--allow-spend", "--spend-file", ledger.toString(),
        "--out", tmp.resolve("x").toString());
    assertThat(r.exit()).isEqualTo(2);
    assertThat(r.err()).contains("has reached its cap");
  }

  /** A paid client stand-in: every call reports 150k input tokens, $0.60 at $4 per million. */
  static final class PricedLlm implements LlmClient {
    final AtomicInteger calls = new AtomicInteger();

    @Override
    public CompletionStage<LlmResponse> complete(LlmRequest request) {
      calls.incrementAndGet();
      var submit = new ContentBlock.ToolUse("t" + calls.get(), "submit_findings",
          Json.mapper().createObjectNode().put("summary", "s").set("findings", Json.mapper().createArrayNode()));
      return CompletableFuture.completedFuture(new LlmResponse(List.of(submit), StopReason.TOOL_USE, "priced", 150_000, 0,
          0, null));
    }

    @Override
    public String model() {
      return "priced";
    }

    @Override
    public String provider() {
      return "priced-provider";
    }
  }

  @Test
  void aPaidRunStopsBeforeItCouldPassItsCapAndRecordsTheSpend() throws Exception {
    Path ledger = tmp.resolve("spend.json");
    Path out = tmp.resolve("paid");
    var llm = new PricedLlm();
    // Per-session cap $1; run cap $2.50; one session at a time. After 3 packets ($1.80), a 4th could pass $2.50.
    var r = run(llm, set.toString(), "--configs", "1", "--llm", "claude", "--allow-spend", "--max-run-cost", "2.5",
        "--concurrency", "1", "--spend-file", ledger.toString(), "--out", out.toString());
    assertThat(r.exit()).as(r.err()).isZero();
    assertThat(llm.calls.get()).isEqualTo(3);
    var csv = Files.readAllLines(out.resolve("results.csv"));
    assertThat(csv.stream().filter(l -> l.contains(",SKIPPED,"))).hasSize(2);
    assertThat(SpendLedger.load(ledger).totalUsd()).isEqualTo(1.8, org.assertj.core.data.Offset.offset(1e-9));
    // NFR-07: a paid run records the client's provider and the settings each call sends.
    var settings = org.enrollcheck.core.config.EnrollCheckSettings.from(com.typesafe.config.ConfigFactory.load());
    var meta = Json.mapper().readTree(out.resolve("run.json").toFile()).path("meta");
    assertThat(meta.path("provider").asText()).isEqualTo("priced-provider");
    assertThat(meta.path("model").asText()).isEqualTo("priced");
    assertThat(meta.path("settings").path("max_tokens").asInt()).isEqualTo(settings.maxTokens());
    assertThat(meta.path("settings").has("provider")).isFalse();
    if (settings.defaultConnection().effort() != null) {
      assertThat(meta.path("settings").path("effort").asText()).isEqualTo(settings.defaultConnection().effort());
    }
    assertThat(meta.path("promptHash").asText()).isEqualTo(org.enrollcheck.core.actors.PromptHash.current());
    assertThat(meta.path("configHash").asText()).hasSize(12);
    assertThat(Files.readString(out.resolve("summary.md"))).contains("provider `priced-provider`, model `priced`")
        .contains("`max_tokens=" + settings.maxTokens() + "`");
  }

  @Test
  void withSeveralInFlightTheGuardWaitsForRealCostsInsteadOfStoppingForGood() throws Exception {
    Path ledger = tmp.resolve("spend.json");
    Path out = tmp.resolve("paid4");
    var llm = new PricedLlm();
    // Cap $2.50, $1 reserved per session in flight: 2 start at once; after they report $1.20, a 3rd still fits.
    var r = run(llm, set.toString(), "--configs", "1", "--llm", "claude", "--allow-spend", "--max-run-cost", "2.5",
        "--concurrency", "4", "--spend-file", ledger.toString(), "--out", out.toString());
    assertThat(r.exit()).as(r.err()).isZero();
    assertThat(llm.calls.get()).isEqualTo(3);
    assertThat(Files.readAllLines(out.resolve("results.csv")).stream().filter(l -> l.contains(",SKIPPED,"))).hasSize(2);
  }
}
