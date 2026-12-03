package org.enrollcheck.api;

/**
 * What kind of personal data a field holds, so the app can mask its values (DESIGN.md pattern g, FR-29): a Social
 * Security number, a date of birth, or health information (api 1.3).
 */
public enum SensitiveKind {
  SSN,
  DOB,
  HEALTH
}
