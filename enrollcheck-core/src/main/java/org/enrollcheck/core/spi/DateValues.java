package org.enrollcheck.core.spi;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Reads the date formats documents commonly use: {@code 2026-03-14}, {@code 3/14/2026},
 * {@code 03/14/2026}, {@code March 14, 2026}, {@code Mar 14, 2026} and {@code 14 March 2026}.
 * Strict: an impossible date such as 2/30/2026 does not parse. Shared by standard checks and
 * plugin rules so both read dates the same way.
 */
public final class DateValues {

  private static final List<DateTimeFormatter> FORMATS = List.of(
      f("uuuu-MM-dd"), f("M/d/uuuu"), f("MMMM d, uuuu"), f("MMM d, uuuu"), f("d MMMM uuuu"), f("MMMM d uuuu"));

  private DateValues() {}

  private static DateTimeFormatter f(String pattern) {
    return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.US)
        .withResolverStyle(ResolverStyle.STRICT);
  }

  /** The date the text holds, or empty if it is null, blank or in no known format. */
  public static Optional<LocalDate> parse(String text) {
    if (text == null) {
      return Optional.empty();
    }
    String t = text.strip().replaceAll("\\s+", " ").replaceAll("[.]$", "");
    for (DateTimeFormatter format : FORMATS) {
      try {
        return Optional.of(LocalDate.parse(t, format));
      } catch (DateTimeParseException e) {
        // try the next format
      }
    }
    return Optional.empty();
  }
}
