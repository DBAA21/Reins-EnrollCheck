package org.enrollcheck.cli.html;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lucide icons (ISC, lucide-static 1.70.0), vendored under {@code report/icons/}. DESIGN.md: 16px inline,
 * 2px stroke, color follows the adjacent text. Decorative unless a label is given.
 */
final class Icons {

  private static final Map<String, String> CACHE = new ConcurrentHashMap<>();

  private Icons() {}

  /** A decorative icon: {@code aria-hidden}, because visible text next to it says the same thing. */
  static String icon(String name) {
    return icon(name, 16);
  }

  static String icon(String name, int size) {
    String svg = CACHE.computeIfAbsent(name, Icons::load);
    return svg.replaceFirst("<svg", "<svg aria-hidden=\"true\" focusable=\"false\"")
        .replace("width=\"24\"", "width=\"" + size + "\"")
        .replace("height=\"24\"", "height=\"" + size + "\"");
  }

  private static String load(String name) {
    String path = "report/icons/" + name + ".svg";
    try (InputStream in = Icons.class.getClassLoader().getResourceAsStream(path)) {
      if (in == null) {
        throw new IllegalArgumentException("no icon " + path);
      }
      String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      // Drop the license comment (kept in LICENSE-lucide.txt) and collapse whitespace.
      return raw.replaceAll("(?s)<!--.*?-->", "").replaceAll("\\s+", " ").replace("> <", "><").trim();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
