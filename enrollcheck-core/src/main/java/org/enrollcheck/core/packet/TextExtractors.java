package org.enrollcheck.core.packet;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Picks the extractor for a file by its extension: .pdf, .txt or .md (FR-01). */
public final class TextExtractors {

  private static final Map<String, DocumentTextExtractor> BY_EXTENSION =
      Map.of("pdf", new PdfTextExtractor(), "txt", new PlainTextExtractor(), "md", new PlainTextExtractor());

  private TextExtractors() {}

  public static Optional<DocumentTextExtractor> forFile(Path file) {
    return forName(file.getFileName().toString());
  }

  /** By a file name's extension. */
  public static Optional<DocumentTextExtractor> forName(String name) {
    int dot = name.lastIndexOf('.');
    if (dot < 0) {
      return Optional.empty();
    }
    return Optional.ofNullable(BY_EXTENSION.get(name.substring(dot + 1).toLowerCase(Locale.ROOT)));
  }
}
