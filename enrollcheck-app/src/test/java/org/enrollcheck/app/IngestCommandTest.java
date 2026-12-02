package org.enrollcheck.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

/** {@code ingest} fails fast, before any connection, on an unknown plugin or missing credentials. */
class IngestCommandTest {

  private final ByteArrayOutputStream err = new ByteArrayOutputStream();

  private int run(Map<String, String> env, String... args) {
    var cmd = new IngestCommand();
    cmd.env = env;
    cmd.stderr = new PrintStream(err, true, StandardCharsets.UTF_8);
    return new CommandLine(cmd).execute(args);
  }

  @Test
  void unknownPluginExitsWith2() {
    assertThat(run(Map.of("NEO4J_PASSWORD", "x"), "no-such-plugin")).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("Unknown plugin: no-such-plugin");
  }

  @Test
  void missingPasswordExitsWith2WithoutEchoingAnything() {
    assertThat(run(Map.of("NEO4J_URI", "bolt://localhost:1"), "daycare-ma")).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("NEO4J_PASSWORD is not set");
  }
}
