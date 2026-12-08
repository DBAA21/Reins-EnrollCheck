package org.enrollcheck.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.OrganizationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * DR-17: an organization's time zone and what follows from it. Times are stored and sent as UTC instants; plain dates
 * (a packet's as-of date, a usage month) are calendar values in the organization's zone, made here and nowhere else in
 * the web tier. The zone is the organization's own, or the platform default ({@link TimeSettings}) when none is
 * stored. It is never the server's zone and never a clock's zone.
 */
@Component
@EnableConfigurationProperties(TimeSettings.class)
public class OrgTime {

  private static final Logger log = LoggerFactory.getLogger(OrgTime.class);

  /** Times written by the server (escalation notices): "Mar 8, 2026, 3:00:00 AM EDT", like the browser shows them. */
  private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("MMM d, uuuu, h:mm:ss a z", Locale.US);

  private final OrganizationStore orgs;
  private final TimeSettings settings;

  public OrgTime(OrganizationStore orgs, TimeSettings settings) {
    this.orgs = orgs;
    this.settings = settings;
  }

  /** The platform default zone (ENROLLCHECK_DEFAULT_TIME_ZONE, UTC when unset). */
  public ZoneId defaultZone() {
    return settings.zone();
  }

  /**
   * The organization's zone, read from the store each time (a saved change applies to the next review).
   *
   * @throws org.enrollcheck.core.store.StoreUnavailableException when the store can't be read
   * @throws IllegalStateException when there is no such organization: never a silent default
   */
  public ZoneId zone(OrgId orgId) {
    return zoneOf(orgs.settings(orgId).orElseThrow(() -> new IllegalStateException("no organization " + orgId)));
  }

  /** The stored zone, or the platform default when none is stored. */
  ZoneId zoneOf(OrganizationSettings s) {
    if (s.timeZone() == null) {
      return defaultZone();
    }
    if (!TimeZones.allowed(s.timeZone())) {
      // Only the Settings API writes zones and it checks them; a row changed by hand falls back, and says so.
      log.warn("An organization's stored time zone is not one EnrollCheck accepts; using the platform default");
      return defaultZone();
    }
    return ZoneId.of(s.timeZone());
  }

  /** The calendar date in the organization's zone at {@code now} (FR-03's as-of date for the web). */
  public LocalDate today(OrgId orgId, Instant now) {
    return LocalDate.ofInstant(now, zone(orgId));
  }

  /** An instant as the organization reads it, with seconds and the zone's short name. */
  public static String format(Instant at, ZoneId zone) {
    return FORMAT.format(at.atZone(zone));
  }
}
