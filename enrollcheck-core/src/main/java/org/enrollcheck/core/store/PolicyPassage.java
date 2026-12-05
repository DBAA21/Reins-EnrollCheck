package org.enrollcheck.core.store;

import java.util.Objects;
import java.util.UUID;
import org.enrollcheck.api.Passage;

/** One READY policy passage with the document it belongs to (KL-01). The passage's chunkId is PolicyChunker's id. */
public record PolicyPassage(UUID documentId, String pluginId, String fileName, Passage passage) {
  public PolicyPassage {
    Objects.requireNonNull(documentId, "documentId");
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(fileName, "fileName");
    Objects.requireNonNull(passage, "passage");
  }
}
