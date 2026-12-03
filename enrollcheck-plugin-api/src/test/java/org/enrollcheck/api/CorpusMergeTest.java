package org.enrollcheck.api;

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

  @Test
  void theTitleLineNamesTheSourceOfEveryPassage() {
    var c = Corpus.fromMarkdown("a", "# Rules for cards\n\nIntro, ignored.\n\n## One\ntext 1\n\n## Two\ntext 2\n");
    assertThat(c.passages()).extracting(Passage::source).containsExactly("Rules for cards", "Rules for cards");
    assertThat(Corpus.fromMarkdown("b", "## One\nx\n").passage("b#one").orElseThrow().source()).isNull();
    // A "# " line inside a section is passage text, not a title.
    var inside = Corpus.fromMarkdown("c", "## One\n# not a title\n");
    assertThat(inside.passage("c#one").orElseThrow().source()).isNull();
    assertThat(inside.passage("c#one").orElseThrow().text()).isEqualTo("# not a title");
  }
}
