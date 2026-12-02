package org.enrollcheck.core.knowledge;

import java.util.List;

/**
 * Turns text into a vector for the regulation index (KR-02). The model is configurable (D5); the
 * default is the local all-MiniLM-L6-v2. Implementations are CPU-bound and may block: callers run
 * them outside actor threads.
 */
public interface Embedder {

  /** A stable name recorded with ingested chunks, so a model change is visible. */
  String modelId();

  int dimension();

  List<float[]> embedAll(List<String> texts);

  default float[] embed(String text) {
    return embedAll(List.of(text)).get(0);
  }
}
