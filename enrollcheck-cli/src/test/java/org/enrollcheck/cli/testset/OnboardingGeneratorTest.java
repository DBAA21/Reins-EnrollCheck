package org.enrollcheck.cli.testset;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SPEC section 10: onboarding-ma's committed generated packets equal a fresh seeded run. */
class OnboardingGeneratorTest {

  static final Path SPEC = Path.of("..", "plugin-onboarding-ma", "testset", "generator.yaml");
  static final Path COMMITTED = Path.of("..", "plugin-onboarding-ma", "testset", "packets");

  @TempDir Path tmp;

  static Map<String, String> tree(Path root) throws IOException {
    Map<String, String> out = new TreeMap<>();
    try (var walk = Files.walk(root)) {
      for (Path f : walk.filter(Files::isRegularFile).toList()) {
        String rel = root.relativize(f).toString().replace('\\', '/');
        if (rel.startsWith("ob-g")) {
          out.put(rel, Files.readString(f));
        }
      }
    }
    return out;
  }

  @Test
  void theCommittedSetEqualsAFreshRun() throws Exception {
    var gen = new TestSetGenerator(SPEC);
    gen.generate(tmp, gen.seed());
    assertThat(tree(COMMITTED)).as("regenerate with `enrollcheck generate`, see testset/README.md")
        .isNotEmpty().isEqualTo(tree(tmp));
  }

  /** Applicant attributes are templated: the start date the deadlines count from is the packet's own. */
  @Test
  void applicantAttributesComeFromTheValues() throws Exception {
    var gen = new TestSetGenerator(SPEC);
    gen.generate(tmp, gen.seed());
    String manifest = Files.readString(tmp.resolve("ob-g01").resolve("manifest.json"));
    assertThat(manifest).doesNotContain("{{").contains("\"startDate\" : \"2026-");
  }
}
