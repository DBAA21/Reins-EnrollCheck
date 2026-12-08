package org.enrollcheck.web;

import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * DR-17: the platform default time zone, {@code enrollcheck.time.default-zone} from {@code
 * ENROLLCHECK_DEFAULT_TIME_ZONE} (UTC when unset or blank). A new organization gets it written at creation; an
 * organization with no stored zone (created before V10) follows it. A zone {@link TimeZones} refuses stops the app at
 * start in every profile, naming the variable.
 */
@ConfigurationProperties("enrollcheck.time")
public record TimeSettings(String defaultZone) {

  public TimeSettings {
    defaultZone = defaultZone == null || defaultZone.isBlank() ? "UTC" : defaultZone.strip();
    if (!TimeZones.allowed(defaultZone)) {
      throw new IllegalArgumentException("ENROLLCHECK_DEFAULT_TIME_ZONE must be an IANA region time zone such as "
          + "America/New_York, or UTC; it is " + defaultZone + ".");
    }
  }

  ZoneId zone() {
    return ZoneId.of(defaultZone);
  }
}
