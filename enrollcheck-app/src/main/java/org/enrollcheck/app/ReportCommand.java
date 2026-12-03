package org.enrollcheck.app;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import org.enrollcheck.app.html.ReportHtmlWriter;
import org.enrollcheck.core.plugin.PluginRegistry;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code enrollcheck report <report.json | reports-dir>...}: writes the static report page for each report
 * (DECISIONS D6). Reads only files; no LLM, no database.
 *
 * <p>Exit codes: 0 every page written; 2 a path is missing, a file is not a readable report, or two reports
 * name the same session.
 */
@Command(name = "report", mixinStandardHelpOptions = true,
    description = "Write the report page (HTML) for review reports.")
public final class ReportCommand implements Callable<Integer> {

  @Parameters(arity = "1..*", paramLabel = "<report>",
      description = "A report .json file, or a folder of them (such as reports/ or an eval run's predictions/reports/).")
  List<Path> inputs;

  @Option(names = "--out", description = "Folder for the pages. Default: report-html/ beside the reports folder.")
  Path out;

  @Option(names = "--zone", description = "Time zone for timestamps. Default: this computer's.")
  ZoneId zone;

  PrintStream stdout = System.out;
  PrintStream stderr = System.err;

  @Override
  public Integer call() {
    var writer = new ReportHtmlWriter(PluginRegistry.fromClasspath(), zone != null ? zone : ZoneId.systemDefault());
    int failures = 0;
    java.util.Set<Path> written = new java.util.HashSet<>();
    for (Path input : inputs) {
      List<Path> files;
      try {
        files = reportsIn(input);
      } catch (IOException e) {
        stderr.println("Can't read " + input + ": " + e.getMessage());
        failures++;
        continue;
      }
      for (Path f : files) {
        try {
          Path page = writer.pagePathFor(f, out);
          if (!written.add(page.toAbsolutePath().normalize())) {
            stderr.println("Skipped " + f + ": a page for the same session was already written in this run (" + page + ")");
            failures++;
            continue;
          }
          stdout.println("Report page: " + writer.writeFromFile(f, out));
        } catch (IOException | RuntimeException e) {
          stderr.println("Can't write the page for " + f + ": " + e.getMessage());
          failures++;
        }
      }
    }
    return failures == 0 ? 0 : 2;
  }

  private static List<Path> reportsIn(Path input) throws IOException {
    if (Files.isRegularFile(input)) {
      return List.of(input);
    }
    if (!Files.isDirectory(input)) {
      throw new IOException("no such file or folder");
    }
    try (Stream<Path> s = Files.list(input)) {
      List<Path> files = new ArrayList<>(s.filter(p -> p.toString().endsWith(".json") && Files.isRegularFile(p))
          .sorted().toList());
      if (files.isEmpty()) {
        throw new IOException("no .json reports in this folder");
      }
      return files;
    }
  }
}
