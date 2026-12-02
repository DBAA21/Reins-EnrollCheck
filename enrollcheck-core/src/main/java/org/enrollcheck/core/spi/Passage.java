package org.enrollcheck.core.spi;

import java.util.Objects;

/** One regulation passage. {@code chunkId} is stable and is what citations refer to. */
public record Passage(String chunkId, String section, String text) {
  public Passage {
    Objects.requireNonNull(chunkId, "chunkId");
    Objects.requireNonNull(section, "section");
    Objects.requireNonNull(text, "text");
  }
}
