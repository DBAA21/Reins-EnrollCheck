package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The local embedding model runs offline and ranks related text closer (D5, KR-02). */
class MiniLmEmbedderTest {

  private static final MiniLmEmbedder EMBEDDER = new MiniLmEmbedder();

  private static double cosine(float[] a, float[] b) {
    double dot = 0, na = 0, nb = 0;
    for (int i = 0; i < a.length; i++) {
      dot += a[i] * b[i];
      na += a[i] * a[i];
      nb += b[i] * b[i];
    }
    return dot / Math.sqrt(na * nb);
  }

  @Test
  void embedsDeterministicallyWithTheIndexDimension() {
    var v = EMBEDDER.embedAll(List.of("signed request form", "signed request form"));
    assertThat(v.get(0)).hasSize(MiniLmEmbedder.DIMENSION).containsExactly(v.get(1));
  }

  @Test
  void relatedTextIsCloserThanUnrelatedText() {
    float[] q = EMBEDDER.embed("how long is a medical check-up valid");
    float[] near = EMBEDDER.embed("a physical examination must have been completed within one year");
    float[] far = EMBEDDER.embed("vehicles must carry a seat belt cutter");
    assertThat(cosine(q, near)).isGreaterThan(cosine(q, far));
  }
}
