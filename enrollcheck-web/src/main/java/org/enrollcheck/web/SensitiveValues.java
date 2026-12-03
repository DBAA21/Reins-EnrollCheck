package org.enrollcheck.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.SensitiveKind;
import org.enrollcheck.core.util.Json;

/**
 * FR-29 and DESIGN.md pattern g: the values of one packet that the plugin marks as sensitive (Social Security
 * numbers, dates of birth, health information). They come from the applicant form and from the fields the
 * Reviewer recorded (its {@code record_document_fields} calls in the audit log). The API masks them in text it
 * writes itself (summaries, Second-check reasons, audit payloads) and flags evidence that contains them, so the
 * browser hides it until a person reveals it (a reveal is logged, FR-30).
 */
public final class SensitiveValues {

  /** What a masked value is replaced with. */
  public static final String MASK = "••••";

  /** Shorter values (a "1", a "no") would mask ordinary text, so they are not matched. */
  private static final int MIN_LENGTH = 4;

  private final Map<String, SensitiveKind> values;

  private SensitiveValues(Map<String, SensitiveKind> values) {
    this.values = values;
  }

  public static final SensitiveValues NONE = new SensitiveValues(Map.of());

  /** The packet's marked applicant answers, plus the marked fields recorded in its audit log, if it has one. */
  public static SensitiveValues of(StoredPacket s, EnrollCheckPlugin plugin) {
    var set = plugin.requirements();
    Map<String, SensitiveKind> found = new LinkedHashMap<>();
    s.applicant().forEach((field, value) -> set.sensitivity(field).ifPresent(k -> add(found, value, k)));
    if (s.trajectoryPath() != null && Files.exists(Path.of(s.trajectoryPath()))) {
      try (var lines = Files.lines(Path.of(s.trajectoryPath()))) {
        lines.forEach(line -> {
          try {
            var e = Json.mapper().readTree(line);
            var p = e.path("payload");
            if (e.path("eventType").asText().equals("TOOL_CALL")
                && p.path("tool").asText().equals("record_document_fields")) {
              for (var f : p.path("input").path("fields")) {
                set.sensitivity(f.path("name").asText()).ifPresent(k -> add(found, f.path("value").asText(""), k));
              }
            }
          } catch (IOException ignored) {
            // a cut-off line
          }
        });
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return new SensitiveValues(sortedLongestFirst(found));
  }

  private static void add(Map<String, SensitiveKind> found, String value, SensitiveKind kind) {
    if (value != null && value.strip().length() >= MIN_LENGTH && !value.equals("null")) {
      found.putIfAbsent(value.strip(), kind);
      if (kind == SensitiveKind.DOB) {
        // The form gives an ISO date; documents often write the same date the US way.
        try {
          var d = java.time.LocalDate.parse(value.strip());
          found.putIfAbsent(String.format(Locale.ROOT, "%02d/%02d/%04d", d.getMonthValue(), d.getDayOfMonth(),
              d.getYear()), kind);
          found.putIfAbsent(String.format(Locale.ROOT, "%d/%d/%04d", d.getMonthValue(), d.getDayOfMonth(),
              d.getYear()), kind);
        } catch (java.time.format.DateTimeParseException notIso) {
          // kept as written
        }
      }
    }
  }

  /** Longest first, so a full date is masked before a part of it could be. */
  private static Map<String, SensitiveKind> sortedLongestFirst(Map<String, SensitiveKind> found) {
    Map<String, SensitiveKind> out = new LinkedHashMap<>();
    found.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<String, SensitiveKind> e) -> -e.getKey().length()))
        .forEach(e -> out.put(e.getKey(), e.getValue()));
    return out;
  }

  public boolean isEmpty() {
    return values.isEmpty();
  }

  /** The kind of the first sensitive value in {@code text}, as the frontend names it ("dob"), or empty. */
  public Optional<String> in(String text) {
    if (text == null) {
      return Optional.empty();
    }
    return values.entrySet().stream().filter(e -> text.contains(e.getKey())).findFirst()
        .map(e -> e.getValue().name().toLowerCase(Locale.ROOT));
  }

  /** A sensitive value's place in a text, half-open {@code [start, end)}, with its kind as the frontend names it. */
  public record Span(int start, int end, String kind) {}

  /**
   * Every place a sensitive value occurs in {@code text}, in order and never overlapping, so the document viewer can
   * hide exactly those characters until a person reveals them. Overlapping matches merge into one range (with the kind
   * of the value it starts with), so no part of either value is left out.
   */
  public List<Span> spans(String text) {
    if (text == null || values.isEmpty()) {
      return List.of();
    }
    SensitiveKind[] at = new SensitiveKind[text.length()];
    values.forEach((v, kind) -> {
      for (int i = text.indexOf(v); i >= 0; i = text.indexOf(v, i + 1)) {
        for (int j = i; j < i + v.length(); j++) {
          if (at[j] == null) {
            at[j] = kind;
          }
        }
      }
    });
    List<Span> out = new java.util.ArrayList<>();
    for (int i = 0; i < at.length; ) {
      if (at[i] == null) {
        i++;
        continue;
      }
      int start = i;
      SensitiveKind kind = at[i];
      while (i < at.length && at[i] != null) {
        i++;
      }
      out.add(new Span(start, i, kind.name().toLowerCase(Locale.ROOT)));
    }
    return List.copyOf(out);
  }

  public String mask(String text) {
    if (text == null || values.isEmpty()) {
      return text;
    }
    String out = text;
    for (String v : values.keySet()) {
      out = out.replace(v, MASK);
    }
    return out;
  }

  /** Masks every string inside a JSON-like tree (maps, lists, strings), as the audit payloads are. */
  @SuppressWarnings("unchecked")
  public Object maskTree(Object node) {
    if (values.isEmpty() || node == null) {
      return node;
    }
    if (node instanceof String s) {
      return mask(s);
    }
    if (node instanceof Map<?, ?> m) {
      Map<String, Object> out = new LinkedHashMap<>();
      ((Map<String, Object>) m).forEach((k, v) -> out.put(k, maskTree(v)));
      return out;
    }
    if (node instanceof List<?> l) {
      return l.stream().map(this::maskTree).toList();
    }
    return node;
  }
}
