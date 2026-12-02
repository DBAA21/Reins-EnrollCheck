package org.enrollcheck.app;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.Callable;
import org.enrollcheck.app.testset.TestSetGenerator;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code enrollcheck generate <generator.yaml> --out <dir>}: writes the seeded synthetic test set
 * (SPEC section 9). Packets it generated before (the YAML's packetPrefix) are replaced; any other
 * folder in {@code --out}, such as hand-written cases, is left alone.
 */
@Command(name = "generate", mixinStandardHelpOptions = true,
    description = "Generate a plugin's labeled synthetic test set from its generator.yaml.")
public final class GenerateCommand implements Callable<Integer> {

  @Parameters(index = "0", paramLabel = "<generator.yaml>")
  Path spec;

  @Option(names = "--out", required = true, description = "Folder for the packets.")
  Path out;

  @Option(names = "--seed", description = "Overrides the seed in the YAML.")
  Long seed;

  PrintStream stdout = System.out;

  @Override
  public Integer call() throws Exception {
    var generator = new TestSetGenerator(spec);
    long s = seed != null ? seed : generator.seed();
    String prefix = generator.packetPrefix();
    Files.createDirectories(out);
    try (var dirs = Files.list(out)) {
      for (Path d : dirs.filter(p -> Files.isDirectory(p) && p.getFileName().toString().startsWith(prefix)).toList()) {
        try (var walk = Files.walk(d)) {
          for (Path f : walk.sorted(Comparator.reverseOrder()).toList()) {
            Files.delete(f);
          }
        }
      }
    }
    var ids = generator.generate(out, s);
    stdout.println("Generated " + ids.size() + " packets (" + ids.get(0) + ".." + ids.get(ids.size() - 1)
        + ") with seed " + s + " in " + out);
    return 0;
  }
}
