package org.enrollcheck.cli;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.core.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

/** The app finds plugins only at runtime, through ServiceLoader (FR-02, SPEC section 4). */
class PluginDiscoveryTest {

  @Test
  void findsTheStubPluginOnTheRuntimeClasspath() {
    assertThat(PluginRegistry.fromClasspath().ids()).contains("library-card");
  }

  @Test
  void appSourcesDoNotReferencePluginClasses() throws Exception {
    try (var files = java.nio.file.Files.walk(java.nio.file.Path.of("src/main/java"))) {
      var offenders = files.filter(java.nio.file.Files::isRegularFile)
          .filter(f -> {
            try {
              return java.nio.file.Files.readString(f).contains("org.enrollcheck.plugin");
            } catch (java.io.IOException e) {
              throw new java.io.UncheckedIOException(e);
            }
          })
          .toList();
      assertThat(offenders).isEmpty();
    }
  }
}
