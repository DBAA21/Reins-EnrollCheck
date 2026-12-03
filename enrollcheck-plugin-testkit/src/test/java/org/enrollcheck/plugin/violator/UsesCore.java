package org.enrollcheck.plugin.violator;

import org.enrollcheck.core.plugin.PluginRegistry;

/** Deliberately breaks PX-01, so the boundary rule's self-test has something to catch. */
public final class UsesCore {

  private UsesCore() {}

  public static int plugins() {
    return PluginRegistry.fromClasspath().ids().size();
  }
}
