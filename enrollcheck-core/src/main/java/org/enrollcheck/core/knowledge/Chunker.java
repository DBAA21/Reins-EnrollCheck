package org.enrollcheck.core.knowledge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.enrollcheck.core.spi.Corpus;
import org.enrollcheck.core.spi.Passage;

/**
 * Splits a corpus into chunks (KR-01). Each passage is one regulation section; it stays one chunk
 * when it fits the embedding model, and otherwise falls back to fixed-size word windows with
 * overlap. Ids are a pure function of the corpus, so re-ingesting gives the same chunkIds:
 * {@code <passageId>} for a whole passage, {@code <passageId>~<n>} (n from 1) for its windows.
 */
public final class Chunker {

  /** About 180 words stays under MiniLM's 256 word pieces for regulation prose. */
  public static final int DEFAULT_MAX_WORDS = 180;
  public static final int DEFAULT_OVERLAP_WORDS = 30;

  private final int maxWords;
  private final int overlapWords;

  public Chunker() {
    this(DEFAULT_MAX_WORDS, DEFAULT_OVERLAP_WORDS);
  }

  public Chunker(int maxWords, int overlapWords) {
    if (maxWords < 2 || overlapWords < 0 || overlapWords >= maxWords) {
      throw new IllegalArgumentException("need maxWords >= 2 and 0 <= overlapWords < maxWords");
    }
    this.maxWords = maxWords;
    this.overlapWords = overlapWords;
  }

  public List<Chunk> chunk(Corpus corpus) {
    List<Chunk> out = new ArrayList<>();
    for (Passage p : corpus.passages()) {
      String[] words = p.text().strip().split("\\s+");
      if (words.length <= maxWords) {
        out.add(new Chunk(p.chunkId(), p.chunkId(), p.section(), p.text(), out.size()));
        continue;
      }
      int step = maxWords - overlapWords;
      int n = 1;
      for (int start = 0; start < words.length; start += step) {
        int end = Math.min(words.length, start + maxWords);
        String text = String.join(" ", Arrays.copyOfRange(words, start, end));
        out.add(new Chunk(p.chunkId() + "~" + n++, p.chunkId(), p.section(), text, out.size()));
        if (end == words.length) {
          break;
        }
      }
    }
    return out;
  }
}
