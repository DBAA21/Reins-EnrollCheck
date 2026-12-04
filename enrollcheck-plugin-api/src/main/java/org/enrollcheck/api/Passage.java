package org.enrollcheck.api;

import java.util.Objects;

/**
 * One regulation passage. {@code chunkId} is stable and is what citations refer to. {@code source} names the document
 * it comes from, as staff read it (api 1.4; may be null).
 */
public record Passage(String chunkId, String section, String text, String source) {
  public Passage {
    Objects.requireNonNull(chunkId, "chunkId");
    Objects.requireNonNull(section, "section");
    Objects.requireNonNull(text, "text");
  }

  /** Without a source name (api 1.3 shape). */
  public Passage(String chunkId, String section, String text) {
    this(chunkId, section, text, null);
  }
}
