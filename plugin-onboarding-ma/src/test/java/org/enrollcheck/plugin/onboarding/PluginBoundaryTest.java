package org.enrollcheck.plugin.onboarding;

import org.enrollcheck.testkit.PluginBoundaryRules;
import org.junit.jupiter.api.Test;

/**
 * PX-01: this plugin uses only enrollcheck-plugin-api; its tests use the testkit too, and nothing touches
 * the core. The rule's own self-test (it catches a plugin class that uses the core) is in the testkit.
 */
class PluginBoundaryTest {

  @Test
  void usesOnlyThePluginApi() {
    PluginBoundaryRules.check("org.enrollcheck.plugin.onboarding");
  }
}
