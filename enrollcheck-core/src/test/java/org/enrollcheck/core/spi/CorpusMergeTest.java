package org.enrollcheck.core.spi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class CorpusMergeTest {

  @Test
  void keepsEverySourceInOrder() {
    var a = Corpus.fromMarkdown("a", "# A\n\n## One\ntext 1\n\n## Two\ntext 2\n");
    var b = Corpus.fromMarkdown("b", "## One\nother text\n");
    var merged = Corpus.merge(List.of(a, b));
    assertThat(merged.passages()).extracting(Passage::chunkId).containsExactly("a#one", "a#two", "b#one");
    assertThat(merged.passage("b#one")).hasValueSatisfying(p -> assertThat(p.text()).isEqualTo("other text"));
  }

  @Test
  void rejectsAChunkIdInTwoSources() {
    var a = Corpus.fromMarkdown("a", "## One\nx\n");
    assertThatThrownBy(() -> Corpus.merge(List.of(a, a)))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("a#one");
  }
}
