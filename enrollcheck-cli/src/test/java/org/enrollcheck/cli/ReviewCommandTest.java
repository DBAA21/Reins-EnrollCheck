package org.enrollcheck.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/** The CLI runs the stub packets end to end with the offline LLM (no key, no network). */
class ReviewCommandTest {

  @TempDir Path out;

  private static final Path SAMPLES = Path.of("..", "plugin-stub", "samples");
  private static final Path DAYCARE_SAMPLES = Path.of("..", "plugin-daycare-ma", "samples");

  private record Run(int exit, String stdout, String stderr) {}

  private Run run(String stdin, String... args) {
    var cmd = new ReviewCommand();
    var o = new ByteArrayOutputStream();
    var e = new ByteArrayOutputStream();
    cmd.stdout = new PrintStream(o, true);
    cmd.stderr = new PrintStream(e, true);
    cmd.stdin = new BufferedReader(new StringReader(stdin));
    int exit = new CommandLine(cmd).execute(args);
    return new Run(exit, o.toString(), e.toString());
  }

  private ReviewReport onlyReport() throws Exception {
    try (var files = Files.list(out.resolve("reports"))) {
      var list = files.toList();
      assertThat(list).hasSize(1);
      return Json.mapper().readValue(list.get(0).toFile(), ReviewReport.class);
    }
  }

  @Test
  void missingDocumentIsFoundAndTheReminderApprovedAtTheConsole() throws Exception {
    var r = run("approve\n", SAMPLES.resolve("missing-address").toString(), "--llm", "fake", "--out", out.toString());

    assertThat(r.exit()).as(r.stderr()).isZero();
    assertThat(r.stdout()).contains("Status: COMPLETED").contains("MISSING").contains("LC-01")
        .contains("2 Proof of address").contains("reminder_email to applicant: EXECUTED");
    var report = onlyReport();
    assertThat(report.findings()).singleElement().satisfies(f -> assertThat(f.requirementId()).isEqualTo("LC-01"));
    assertThat(Path.of(report.trajectoryPath())).exists();
    // D6: the report page is written beside reports/ and named in the output.
    Path page = out.resolve("report-html").resolve(report.sessionId() + ".html");
    assertThat(page).exists();
    assertThat(r.stdout()).contains("Report page: " + page);
    assertThat(Files.readString(page)).contains("LC-01").contains("Approved, saved to outbox");
  }

  @Test
  void aReportPageFailureDoesNotChangeTheResult() throws Exception {
    var cmd = new ReviewCommand();
    var o = new ByteArrayOutputStream();
    var e = new ByteArrayOutputStream();
    cmd.stdout = new PrintStream(o, true);
    cmd.stderr = new PrintStream(e, true);
    cmd.stdin = new BufferedReader(new StringReader("approve\n"));
    cmd.pageWriter = (report, dir) -> {
      throw new java.io.IOException("disk full");
    };
    int exit = new CommandLine(cmd).execute(SAMPLES.resolve("missing-address").toString(), "--llm", "fake",
        "--out", out.toString());

    assertThat(exit).isZero();
    assertThat(e.toString()).contains("Couldn't write the report page: disk full");
    assertThat(o.toString()).contains("Status: COMPLETED");
    assertThat(onlyReport().findings()).hasSize(1);
  }

  @Test
  void autoRejectNeverExecutes() throws Exception {
    var r = run("", SAMPLES.resolve("missing-address").toString(), "--llm", "fake", "--approver", "auto_reject",
        "--out", out.toString());
    assertThat(r.exit()).isZero();
    assertThat(r.stdout()).contains("REJECTED by policy:auto-reject");
  }

  @Test
  void completePacketHasNoFindings() throws Exception {
    var r = run("", SAMPLES.resolve("complete").toString(), "--llm", "fake", "--out", out.toString());
    assertThat(r.exit()).isZero();
    assertThat(r.stdout()).contains("No issues found.");
    assertThat(onlyReport().actions()).isEmpty();
  }

  @Test
  void groundedDaycareReviewProposesButNeverVerifiesOrActs() throws Exception {
    var r = run("", DAYCARE_SAMPLES.resolve("missing-exam").toString(), "--llm", "fake",
        "--config", "grounded", "--out", out.toString());
    assertThat(r.exit()).as(r.stderr()).isZero();
    var report = onlyReport();
    assertThat(report.findings()).singleElement().satisfies(f -> {
      assertThat(f.requirementId()).isEqualTo("DC-02");
      assertThat(f.status().name()).isEqualTo("PROPOSED");
    });
    assertThat(report.actions()).isEmpty();
  }

  @Test
  void llmOnlyRunsTheBaselineWithoutRules() throws Exception {
    var r = run("", DAYCARE_SAMPLES.resolve("missing-exam").toString(), "--llm", "fake",
        "--config", "llm_only", "--out", out.toString());
    assertThat(r.exit()).as(r.stderr()).isZero();
    // The offline fake submits no findings, and config 1 runs no rules, so nothing is reported.
    assertThat(onlyReport().findings()).isEmpty();
    assertThat(Files.readString(Path.of(onlyReport().trajectoryPath()))).contains("\"config\":\"LLM_ONLY\"")
        .doesNotContain("RULE_RESULT");
  }

  @Test
  void neo4jStoreWithoutCredentialsFailsFast() throws Exception {
    var cmd = new ReviewCommand();
    var e = new ByteArrayOutputStream();
    cmd.stderr = new PrintStream(e, true);
    cmd.env = java.util.Map.of();
    int exit = new CommandLine(cmd).execute(SAMPLES.resolve("missing-address").toString(), "--llm", "fake",
        "--store", "neo4j", "--out", out.toString());
    assertThat(exit).isEqualTo(2);
    assertThat(e.toString()).contains("Cannot connect to Neo4j").contains("NEO4J_PASSWORD is not set");
    assertThat(out.resolve("reports")).doesNotExist();
  }

  @Test
  void invalidPacketIsRejectedBeforeAnySession() throws Exception {
    Files.writeString(out.resolve("manifest.json"), "{ \"packetId\": \"x\" }");
    var r = run("", out.toString(), "--llm", "fake", "--out", out.toString());
    assertThat(r.exit()).isEqualTo(2);
    assertThat(r.stderr()).contains("The packet can't be reviewed").contains("pluginId is required");
    assertThat(out.resolve("reports")).doesNotExist();
  }

  @Test
  void unknownPluginIsRejected() throws Exception {
    Path p = out.resolve("p");
    Files.createDirectories(p);
    Files.writeString(p.resolve("a.txt"), "x");
    Files.writeString(p.resolve("manifest.json"), """
        { "packetId": "x", "pluginId": "nope", "asOfDate": "2026-09-01",
          "documents": [ { "documentId": "d1", "type": "t", "file": "a.txt" } ] }""");
    var r = run("", p.toString(), "--llm", "fake", "--out", out.toString());
    assertThat(r.exit()).isEqualTo(2);
    assertThat(r.stderr()).contains("unknown pluginId 'nope'").contains("library-card");
  }
}
