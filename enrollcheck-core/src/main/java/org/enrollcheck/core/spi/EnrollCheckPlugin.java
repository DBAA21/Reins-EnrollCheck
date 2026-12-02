package org.enrollcheck.core.spi;

import java.util.List;
import java.util.Set;

/**
 * A domain plugin (SPEC section 4). The core finds implementations with {@link
 * java.util.ServiceLoader} and never imports plugin code.
 */
public interface EnrollCheckPlugin {
  /** Matches the manifest's pluginId. */
  String id();

  /** Parsed from the plugin's requirements.yaml. */
  RequirementSet requirements();

  /** Checks beyond the core's standard ones. */
  List<ReviewRule> rules();

  /** Regulation passages with section labels. */
  Corpus corpus();

  /** Action types that need approval, each with a draft template. Unlisted types are denied. */
  Set<ActionType> actionsRequiringApproval();

  default BusinessCalendar calendar() {
    return BusinessCalendar.usFederal();
  }
}
