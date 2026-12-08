package org.enrollcheck.web;

import java.time.ZoneId;
import java.util.List;

/**
 * DR-17: which time zone ids an organization (or the platform default) may use: an IANA region id that Java knows
 * exactly, such as {@code America/New_York} or {@code Pacific/Kiritimati}, or the literal {@code UTC}. Refused: fixed
 * offsets ({@code +05:00}, {@code UTC+5}, {@code Z}), the {@code Etc/*} and {@code SystemV/*} groups, legacy link groups
 * ({@code US/Eastern}, {@code Canada/*}, ...) and short ids without a region ({@code GMT}, {@code EST}, {@code Japan}).
 * Ids are case-sensitive and stored as given, so the browser's Intl API reads the same id.
 */
final class TimeZones {

  /** Legacy link groups: aliases of region ids, kept by tzdata for old systems only. */
  private static final List<String> REFUSED_PREFIXES = List.of("Etc/", "SystemV/", "US/", "Canada/", "Mexico/",
      "Brazil/", "Chile/");

  private TimeZones() {}

  static boolean allowed(String id) {
    if (id == null) {
      return false;
    }
    if (id.equals("UTC")) {
      return true;
    }
    return id.indexOf('/') > 0 && REFUSED_PREFIXES.stream().noneMatch(id::startsWith)
        && ZoneId.getAvailableZoneIds().contains(id);
  }
}
