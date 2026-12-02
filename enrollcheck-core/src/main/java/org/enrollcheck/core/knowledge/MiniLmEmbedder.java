package org.enrollcheck.core.knowledge;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel;
import java.util.List;

/**
 * all-MiniLM-L6-v2 running in-process through ONNX (D5): free, offline, and the same in CI. 384
 * dimensions. The model reads at most 256 word pieces; {@link Chunker} keeps chunks below that.
 */
public final class MiniLmEmbedder implements Embedder {

  public static final String MODEL_ID = "all-minilm-l6-v2";
  public static final int DIMENSION = 384;

  private final EmbeddingModel model = new AllMiniLmL6V2EmbeddingModel();

  @Override
  public String modelId() {
    return MODEL_ID;
  }

  @Override
  public int dimension() {
    return DIMENSION;
  }

  @Override
  public List<float[]> embedAll(List<String> texts) {
    var segments = texts.stream().map(TextSegment::from).toList();
    return model.embedAll(segments).content().stream().map(e -> e.vector()).toList();
  }
}
