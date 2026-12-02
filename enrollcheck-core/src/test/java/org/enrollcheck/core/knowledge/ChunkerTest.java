package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.enrollcheck.core.spi.Corpus;
import org.junit.jupiter.api.Test;

/** KR-01: section chunks with stable ids; long sections fall back to overlapping windows. */
class ChunkerTest {

  private static String words(int n) {
    return IntStream.rangeClosed(1, n).mapToObj(i -> "w" + i).collect(Collectors.joining(" "));
  }

  @Test
  void aShortSectionIsOneChunkWithThePassageId() {
    var corpus = Corpus.fromMarkdown("src", "## A\nshort text\n\n## B\nmore\n");
    assertThat(new Chunker().chunk(corpus)).extracting(Chunk::chunkId, Chunk::passageId, Chunk::seq)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("src#a", "src#a", 0),
            org.assertj.core.groups.Tuple.tuple("src#b", "src#b", 1));
  }

  @Test
  void aLongSectionSplitsIntoOverlappingWindows() {
    var corpus = Corpus.fromMarkdown("src", "## Long\n" + words(25) + "\n");
    // 10-word windows that step 7 words (3 overlap): w1-w10, w8-w17, w15-w24, w22-w25.
    var chunks = new Chunker(10, 3).chunk(corpus);
    assertThat(chunks).extracting(Chunk::chunkId)
        .containsExactly("src#long~1", "src#long~2", "src#long~3", "src#long~4");
    assertThat(chunks).allSatisfy(c -> assertThat(c.passageId()).isEqualTo("src#long"));
    assertThat(chunks.get(0).text()).startsWith("w1 ").endsWith(" w10");
    assertThat(chunks.get(1).text()).startsWith("w8 ").endsWith(" w17");
    assertThat(chunks.get(2).text()).startsWith("w15 ").endsWith(" w24");
    assertThat(chunks.get(3).text()).isEqualTo("w22 w23 w24 w25");
  }

  @Test
  void sameCorpusGivesTheSameChunks() {
    var md = "## One\n" + words(400) + "\n\n## Two\nshort\n";
    assertThat(new Chunker().chunk(Corpus.fromMarkdown("s", md)))
        .isEqualTo(new Chunker().chunk(Corpus.fromMarkdown("s", md)));
  }

  @Test
  void theEmbeddingTextCarriesTheSectionLabel() {
    var chunk = new Chunker().chunk(Corpus.fromMarkdown("s", "## 7.04 Records\nbody\n")).get(0);
    assertThat(chunk.embeddingText()).isEqualTo("7.04 Records\nbody");
  }
}
