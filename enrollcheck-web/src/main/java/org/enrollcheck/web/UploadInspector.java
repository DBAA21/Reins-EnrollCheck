package org.enrollcheck.web;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * DR-13: a file's type is checked by its content, not only its name. Programs are refused whatever they are called;
 * a {@code .pdf} must start like a PDF, a {@code .zip} like a zip, and {@code .txt} or {@code .md} must be UTF-8
 * text without NUL bytes. Answers the plain reason shown to staff, or empty when the content matches.
 */
final class UploadInspector {

  /** The extensions this check understands; an upload setting may list only these (WebSettings). */
  static final java.util.Set<String> SUPPORTED = java.util.Set.of(".pdf", ".zip", ".txt", ".md");

  private UploadInspector() {}

  static Optional<String> problem(String name, String extension, byte[] b) {
    boolean text = extension.equals(".txt") || extension.equals(".md");
    if (executable(b, text)) {
      return Optional.of(name + " can't be used: it is a program, not a document.");
    }
    return switch (extension) {
      case ".pdf" -> pdf(b) ? Optional.empty()
          : Optional.of(name + " can't be used: it is named .pdf but is not a PDF file.");
      case ".zip" -> zip(b) ? Optional.empty() : Optional.of(name + " is not a readable zip file.");
      case ".txt", ".md" -> text(b) ? Optional.empty()
          : Optional.of(name + " can't be used: it is not plain text. Save it as UTF-8 text, or upload a PDF.");
      default -> Optional.of(name + " can't be used: upload PDF, TXT or MD files, or one zip of them.");
    };
  }

  /**
   * Windows (MZ), Linux (ELF), macOS (Mach-O, both byte orders, and universal binaries) and Java class files. For a
   * text file the two-letter MZ prefix is not used: "MZ" can start a word, and a real Windows program fails the text
   * check anyway (it has NUL bytes).
   */
  static boolean executable(byte[] b, boolean text) {
    return !text && starts(b, 0x4D, 0x5A) || starts(b, 0x7F, 'E', 'L', 'F')
        || starts(b, 0xFE, 0xED, 0xFA, 0xCE) || starts(b, 0xFE, 0xED, 0xFA, 0xCF)
        || starts(b, 0xCE, 0xFA, 0xED, 0xFE) || starts(b, 0xCF, 0xFA, 0xED, 0xFE)
        || starts(b, 0xCA, 0xFE, 0xBA, 0xBE);
  }

  /** "%PDF-" within the first 1024 bytes, as PDF readers accept. */
  static boolean pdf(byte[] b) {
    int limit = Math.min(b.length, 1024) - 5;
    for (int i = 0; i <= limit; i++) {
      if (b[i] == '%' && b[i + 1] == 'P' && b[i + 2] == 'D' && b[i + 3] == 'F' && b[i + 4] == '-') {
        return true;
      }
    }
    return false;
  }

  static boolean zip(byte[] b) {
    return starts(b, 'P', 'K', 3, 4) || starts(b, 'P', 'K', 5, 6);
  }

  static boolean text(byte[] b) {
    for (byte x : b) {
      if (x == 0) {
        return false;
      }
    }
    try {
      StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b));
      return true;
    } catch (CharacterCodingException e) {
      return false;
    }
  }

  private static boolean starts(byte[] b, int... prefix) {
    if (b.length < prefix.length) {
      return false;
    }
    for (int i = 0; i < prefix.length; i++) {
      if ((b[i] & 0xFF) != (prefix[i] & 0xFF)) {
        return false;
      }
    }
    return true;
  }
}
