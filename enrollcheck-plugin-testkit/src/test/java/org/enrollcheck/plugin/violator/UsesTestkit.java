package org.enrollcheck.plugin.violator;

import java.util.Set;
import org.enrollcheck.testkit.PluginTestKit;

/** Deliberately uses the testkit, as plugin main code must not (PX-01); for the rule's self-test. */
public final class UsesTestkit {

  private UsesTestkit() {}

  public static Set<String> plugins() {
    return PluginTestKit.discoveredIds();
  }
}
