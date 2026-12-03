package org.enrollcheck.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/** {@code enrollcheck report}: pages from report.json files written by a real (offline) review. */
class ReportCommandTest {

  @TempDir Path out;

  private record Run(int exit, String stdout, String stderr) {}

  private Run report(String... args) {
    var cmd = new ReportCommand();
    var o = new ByteArrayOutputStream();
    var e = new ByteArrayOutputStream();
    cmd.stdout = new PrintStream(o, true);
    cmd.stderr = new PrintStream(e, true);
    int exit = new CommandLine(cmd).execute(args);
    return new Run(exit, o.toString(), e.toString());
  }

  /** Runs the daycare missing-exam sample through `review` (fake LLM, approve) and returns its report file. */
  private Path reviewOnce(Path dir) throws Exception {
    var cmd = new ReviewCommand();
    cmd.stdout = new PrintStream(new ByteArrayOutputStream(), true);
    cmd.stderr = new PrintStream(new ByteArrayOutputStream(), true);
    cmd.stdin = new BufferedReader(new StringReader("approve\n"));
    int exit = new CommandLine(cmd).execute(Path.of("..", "plugin-daycare-ma", "samples", "missing-exam").toString(),
        "--llm", "fake", "--out", dir.toString());
    assertThat(exit).isZero();
    try (var files = Files.list(dir.resolve("reports"))) {
      return files.filter(p -> p.toString().endsWith(".json")).findFirst().orElseThrow();
    }
  }

  private static String sessionId(Path reportJson) throws Exception {
    return Json.mapper().readValue(reportJson.toFile(), ReviewReport.class).sessionId();
  }

  @Test
  void writesHtmlBesideTheReportsFolder() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    Path page = out.resolve("run").resolve("report-html").resolve(sessionId(json) + ".html");
    Files.delete(page); // `review` wrote one already; this checks that `report` writes it again.

    var r = report(json.toString(), "--zone", "UTC");

    assertThat(r.exit()).as(r.stderr()).isZero();
    assertThat(r.stdout()).contains("Report page: " + page);
    String html = Files.readString(page);
    assertThat(html).contains("Packet ").contains("DC-02").contains("Approved, saved to outbox")
        .contains("<li class=\"audit-event\">").doesNotContain("The audit trail isn&#39;t available");
  }

  @Test
  void rendersEveryReportInADirectory() throws Exception {
    Path a = reviewOnce(out.resolve("a"));
    // Two reports in one folder, sharing one trajectories folder.
    Path second = reviewOnce(out.resolve("b"));
    Files.copy(second, a.resolveSibling(second.getFileName()));
    Files.copy(out.resolve("b").resolve("trajectories").resolve(sessionId(second) + ".jsonl"),
        out.resolve("a").resolve("trajectories").resolve(sessionId(second) + ".jsonl"));
    Path pages = out.resolve("pages");

    var r = report(a.getParent().toString(), "--out", pages.toString());

    assertThat(r.exit()).as(r.stderr()).isZero();
    try (var files = Files.list(pages)) {
      assertThat(files.map(p -> p.getFileName().toString()).sorted().toList())
          .containsExactlyElementsOf(List.of(sessionId(a) + ".html", sessionId(second) + ".html").stream().sorted()
              .toList());
    }
  }

  @Test
  void findsTheTrajectoryBesideTheReport() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    // Move the run elsewhere, as when an eval folder is copied: the recorded trajectory path no longer exists.
    Path moved = out.resolve("moved");
    Files.createDirectories(moved.resolve("reports"));
    Files.createDirectories(moved.resolve("trajectories"));
    String id = sessionId(json);
    Files.move(json, moved.resolve("reports").resolve(id + ".json"));
    Files.move(out.resolve("run").resolve("trajectories").resolve(id + ".jsonl"),
        moved.resolve("trajectories").resolve(id + ".jsonl"));

    var r = report(moved.resolve("reports").resolve(id + ".json").toString());

    assertThat(r.exit()).as(r.stderr()).isZero();
    String html = Files.readString(moved.resolve("report-html").resolve(id + ".html"));
    assertThat(html).contains("<li class=\"audit-event\">").doesNotContain("The audit trail isn&#39;t available");
  }

  @Test
  void missingTrajectoryStillRendersWithANotice() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    String id = sessionId(json);
    Files.delete(out.resolve("run").resolve("trajectories").resolve(id + ".jsonl"));

    var r = report(json.toString());

    assertThat(r.exit()).as(r.stderr()).isZero();
    String html = Files.readString(out.resolve("run").resolve("report-html").resolve(id + ".html"));
    assertThat(html).contains("The audit trail isn&#39;t available.").contains("Audit trail (0)").contains("DC-02");
  }

  @Test
  void aCutOffTrajectoryLineIsLeftOutAndReported() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    String id = sessionId(json);
    Files.writeString(out.resolve("run").resolve("trajectories").resolve(id + ".jsonl"), "{\"seq\": 99, \"sess",
        java.nio.file.StandardOpenOption.APPEND);

    var r = report(json.toString());

    assertThat(r.exit()).as(r.stderr()).isZero();
    String html = Files.readString(out.resolve("run").resolve("report-html").resolve(id + ".html"));
    assertThat(html).contains("Part of the audit trail couldn&#39;t be read.").contains("1 line of")
        .contains("<li class=\"audit-event\">");
  }

  @Test
  void aTrajectoryCutInsideAMultiByteCharacterStillGivesAPage() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    String id = sessionId(json);
    // A last line cut off after the first two bytes of "’" (E2 80 99), as when the JVM dies mid-write.
    byte[] cut = {'{', '"', 's', 'e', 'c', 't', 'i', 'o', 'n', '"', ':', '"', 'C', (byte) 0xE2, (byte) 0x80};
    Files.write(out.resolve("run").resolve("trajectories").resolve(id + ".jsonl"), cut,
        java.nio.file.StandardOpenOption.APPEND);

    var r = report(json.toString());

    assertThat(r.exit()).as(r.stderr()).isZero();
    String html = Files.readString(out.resolve("run").resolve("report-html").resolve(id + ".html"));
    assertThat(html).contains("Part of the audit trail couldn&#39;t be read.").contains("<li class=\"audit-event\">");
  }

  @Test
  void aLineWithoutAnEventTypeIsLeftOut() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    String id = sessionId(json);
    Files.writeString(out.resolve("run").resolve("trajectories").resolve(id + ".jsonl"),
        "{\"sessionId\":\"x\",\"seq\":999}\n", java.nio.file.StandardOpenOption.APPEND);

    var r = report(json.toString());

    assertThat(r.exit()).as(r.stderr()).isZero();
    assertThat(Files.readString(out.resolve("run").resolve("report-html").resolve(id + ".html")))
        .contains("1 line of").doesNotContain("<code>999</code>");
  }

  @Test
  void twoRunsOverTheSameFilesGiveIdenticalBytes() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    assertThat(report(json.toString(), "--zone", "UTC", "--out", out.resolve("p1").toString()).exit()).isZero();
    assertThat(report(json.toString(), "--zone", "UTC", "--out", out.resolve("p2").toString()).exit()).isZero();
    String name = sessionId(json) + ".html";
    assertThat(Files.readAllBytes(out.resolve("p2").resolve(name)))
        .isEqualTo(Files.readAllBytes(out.resolve("p1").resolve(name)));
  }

  @Test
  void aSecondReportForTheSameSessionIsNotOverwritten() throws Exception {
    Path json = reviewOnce(out.resolve("run"));
    Path copy = Files.createDirectories(out.resolve("copy").resolve("reports")).resolve(json.getFileName());
    Files.copy(json, copy);
    Path pages = out.resolve("pages");

    var r = report(json.toString(), copy.toString(), "--out", pages.toString());

    assertThat(r.exit()).isEqualTo(2);
    assertThat(r.stderr()).contains("a page for the same session was already written in this run");
    assertThat(r.stdout().lines().filter(l -> l.startsWith("Report page:")).count()).isEqualTo(1);
  }

  @Test
  void invalidPathExitsTwo() throws Exception {
    var missing = report(out.resolve("nope.json").toString());
    assertThat(missing.exit()).isEqualTo(2);
    assertThat(missing.stderr()).contains("nope.json").contains("no such file or folder");

    Path notAReport = out.resolve("x.json");
    Files.writeString(notAReport, "{\"hello\": 1}");
    var bad = report(notAReport.toString());
    assertThat(bad.exit()).isEqualTo(2);
    assertThat(bad.stderr()).contains("Can't write the page for");

    var empty = report(Files.createDirectories(out.resolve("empty")).toString());
    assertThat(empty.exit()).isEqualTo(2);
    assertThat(empty.stderr()).contains("no .json reports");
  }
}
