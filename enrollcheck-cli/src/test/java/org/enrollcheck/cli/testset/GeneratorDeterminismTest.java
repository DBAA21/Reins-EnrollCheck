package org.enrollcheck.cli.testset;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SPEC section 9: a seeded generator, so labels are reproducible and the committed set can be checked. */
class GeneratorDeterminismTest {

  static final Path SPEC = Path.of("..", "plugin-daycare-ma", "testset", "generator.yaml");
  static final Path COMMITTED = Path.of("..", "plugin-daycare-ma", "testset", "packets");

  @TempDir Path tmp;

  /** relative path -> content, for the generated packets (prefix dc-g) only. */
  static Map<String, String> tree(Path root) throws IOException {
    Map<String, String> out = new TreeMap<>();
    try (var walk = Files.walk(root)) {
      for (Path f : walk.filter(Files::isRegularFile).toList()) {
        String rel = root.relativize(f).toString().replace('\\', '/');
        if (rel.startsWith("dc-g")) {
          out.put(rel, Files.readString(f));
        }
      }
    }
    return out;
  }

  @Test
  void theSameSeedGivesByteIdenticalOutput() throws Exception {
    var gen = new TestSetGenerator(SPEC);
    gen.generate(tmp.resolve("a"), 7374);
    gen.generate(tmp.resolve("b"), 7374);
    assertThat(tree(tmp.resolve("a"))).isNotEmpty().isEqualTo(tree(tmp.resolve("b")));
  }

  @Test
  void theCommittedSetEqualsAFreshRun() throws Exception {
    var gen = new TestSetGenerator(SPEC);
    gen.generate(tmp, gen.seed());
    assertThat(tree(COMMITTED)).as("regenerate with `enrollcheck generate`, see testset/README.md")
        .isEqualTo(tree(tmp));
  }

  @Test
  void anotherSeedGivesAnotherSet() throws Exception {
    var gen = new TestSetGenerator(SPEC);
    gen.generate(tmp.resolve("a"), 1);
    gen.generate(tmp.resolve("b"), 2);
    assertThat(tree(tmp.resolve("a"))).isNotEqualTo(tree(tmp.resolve("b")));
  }

  @Test
  void placeholdersRenderDatesInTheRequestedFormat() {
    var v = Map.of("d", "2021-03-04", "n", "Riley Sample");
    assertThat(TestSetGenerator.render("{{n}}: {{d}} / {{d|long}} / {{d|us}}", v))
        .isEqualTo("Riley Sample: 2021-03-04 / March 4, 2021 / 3/4/2021");
    assertThat(TestSetGenerator.render("Signature: {{d|long}}", Map.of("d", ""))).isEqualTo("Signature: ");
  }

  @Test
  void misspellingChangesOnlyTheLastName() {
    String m = TestSetGenerator.misspell("Riley Ann Sample", new Random(3));
    assertThat(m).startsWith("Riley Ann ").isNotEqualTo("Riley Ann Sample").hasSameSizeAs("Riley Ann Sample");
  }
}
