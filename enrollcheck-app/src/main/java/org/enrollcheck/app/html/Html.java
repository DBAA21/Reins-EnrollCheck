package org.enrollcheck.app.html;

/** HTML escaping. Every string that reaches the page goes through here: most of it is LLM or document text. */
final class Html {

  private Html() {}

  /** Escapes text for element content and for double- or single-quoted attribute values. */
  static String esc(String s) {
    if (s == null) {
      return "";
    }
    StringBuilder sb = new StringBuilder(s.length() + 16);
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '&' -> sb.append("&amp;");
        case '<' -> sb.append("&lt;");
        case '>' -> sb.append("&gt;");
        case '"' -> sb.append("&quot;");
        case '\'' -> sb.append("&#39;");
        default -> sb.append(c);
      }
    }
    return sb.toString();
  }

  /** "reminder_email" → "Reminder email" (sentence case, DESIGN.md pattern h). */
  static String humanize(String id) {
    if (id == null || id.isBlank()) {
      return "";
    }
    String s = id.replace('_', ' ').replace('-', ' ').trim();
    return Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }
}
