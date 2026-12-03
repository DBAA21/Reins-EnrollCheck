package org.enrollcheck.plugin.onboarding;

import java.nio.file.Path;
import org.enrollcheck.testkit.PluginExtraction;
import org.junit.jupiter.api.Test;

/** PX-02 and PX-03: this module builds and tests the same when it is copied out of the repository. */
class PluginExtractionTest {

  @Test
  void theModuleIsSelfContained() {
    PluginExtraction.assertSelfContained(Path.of(""));
  }
}
