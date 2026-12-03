package org.enrollcheck.core.requirements;

import org.enrollcheck.api.model.FindingType;

/**
 * The plain-language sentence for a rule finding whose rule gave none (FR-10). It uses only the finding
 * type and the plugin's label for the document type, so it holds no domain words of its own.
 */
public final class FindingSummaries {

  private FindingSummaries() {}

  public static String of(FindingType type, String documentLabel) {
    return switch (type) {
      case MISSING -> documentLabel + " is missing.";
      case EXPIRED -> documentLabel + " is out of date.";
      case UNSIGNED -> documentLabel + " is not signed.";
      case LATE -> documentLabel + " was completed after its deadline.";
      case INCONSISTENT -> "The documents don't match each other.";
    };
  }
}
