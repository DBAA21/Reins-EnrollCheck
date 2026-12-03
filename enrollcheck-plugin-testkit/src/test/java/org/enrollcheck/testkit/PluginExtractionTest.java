package org.enrollcheck.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginExtractionTest {

  @TempDir Path module;

  private void write(String path, String text) throws Exception {
    Path f = module.resolve(path);
    Files.createDirectories(f.getParent());
    Files.writeString(f, text);
  }

  @Test
  void aModuleWithoutParentAndWithoutOutsidePathsIsSelfContained() throws Exception {
    write("pom.xml", "<project><artifactId>p</artifactId></project>");
    write("src/test/java/T.java", "Path SAMPLES = Path.of(\"samples\"); // a ... ellipsis is fine");
    write("README.md", "Uses the enrollcheck-plugin-api and https://example.org/enrollcheck-docs/ page.");
    write("target/leftover.txt", "../ignored because it is build output");
    assertThat(PluginExtraction.problems(module)).isEmpty();
  }

  @Test
  void aParentPomIsReported() throws Exception {
    write("pom.xml", "<project><parent><artifactId>enrollcheck-parent</artifactId></parent></project>");
    assertThat(PluginExtraction.problems(module)).singleElement().asString().contains("parent");
  }

  @Test
  void pathsThatLeaveTheModuleAreReported() throws Exception {
    write("pom.xml", "<project/>");
    write("src/test/java/A.java", "Path p = Path.of(\"..\", \"samples\");");
    write("src/test/java/B.java", "Path p = Path.of(\"../DESIGN.md\");");
    write("testset/README.md", "Run: java -jar ../enrollcheck-cli/target/enrollcheck.jar");
    write("samples/README.md", "java -jar enrollcheck-cli/target/enrollcheck.jar review plugin-x/samples/a");
    assertThat(PluginExtraction.problems(module)).hasSize(4);
    assertThatThrownBy(() -> PluginExtraction.assertSelfContained(module)).isInstanceOf(AssertionError.class);
  }
}
