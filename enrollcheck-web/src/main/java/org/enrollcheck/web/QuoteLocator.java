package org.enrollcheck.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Where an evidence quote sits in a page's text, for the document viewer's highlight. It matches the way the code
 * pre-check does ({@code CitationCheck.normalize}: case and runs of white space don't count), so a quote that passed
 * the check is found, and it maps the match back to offsets in the original text.
 */
final class QuoteLocator {

  /** A half-open range {@code [start, end)} of the page text. */
  record Span(int start, int end) {}

  private QuoteLocator() {}

  /** The first place {@code quote} occurs in {@code text}, or empty when it isn't there (or is blank). */
  static Optional<Span> find(String text, String quote) {
    if (text == null || quote == null) {
      return Optional.empty();
    }
    Normalized page = Normalized.of(text);
    String q = Normalized.of(quote).text.strip();
    if (q.isEmpty()) {
      return Optional.empty();
    }
    int at = page.text.indexOf(q);
    if (at < 0) {
      return Optional.empty();
    }
    return Optional.of(new Span(page.origin[at], page.origin[at + q.length() - 1] + 1));
  }

  /**
   * Lower case, each run of white space as one space, and for each kept character its index in the original. Same
   * rules as {@code CitationCheck.normalize}: white space is the regex {@code \s} set, lower case is {@link
   * Locale#ROOT}.
   */
  private record Normalized(String text, int[] origin) {
    static Normalized of(String raw) {
      StringBuilder out = new StringBuilder(raw.length());
      List<Integer> origin = new ArrayList<>(raw.length());
      for (int i = 0; i < raw.length(); i++) {
        char c = raw.charAt(i);
        if (c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r') {
          if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
            origin.add(i);
            out.append(' ');
          }
        } else {
          String lower = String.valueOf(c).toLowerCase(Locale.ROOT);
          for (int k = 0; k < lower.length(); k++) {
            origin.add(i);
          }
          out.append(lower);
        }
      }
      return new Normalized(out.toString(), origin.stream().mapToInt(Integer::intValue).toArray());
    }
  }
}
