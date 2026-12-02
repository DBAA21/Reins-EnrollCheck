package org.enrollcheck.core.knowledge;

import java.util.Objects;

/**
 * One embedded piece of a regulation passage. {@code passageId} is the passage's chunkId, which is
 * what citations use; a passage short enough to embed whole has one chunk with the same id.
 * {@code seq} orders chunks within the plugin's corpus (NEXT edges follow it).
 */
public record Chunk(String chunkId, String passageId, String section, String text, int seq) {
  public Chunk {
    Objects.requireNonNull(chunkId, "chunkId");
    Objects.requireNonNull(passageId, "passageId");
    Objects.requireNonNull(section, "section");
    Objects.requireNonNull(text, "text");
  }

  /** What is embedded: the section label gives the chunk its context. */
  public String embeddingText() {
    return section + "\n" + text;
  }
}
