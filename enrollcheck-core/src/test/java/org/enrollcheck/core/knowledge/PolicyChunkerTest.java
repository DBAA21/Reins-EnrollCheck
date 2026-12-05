package org.enrollcheck.core.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.enrollcheck.api.Passage;
import org.junit.jupiter.api.Test;

/** KL-01, review finding 14: policy passages are citable units; embedding chunks reuse the Chunker windows. */
class PolicyChunkerTest {

  static final String TEXT = """
      # Visitor rules
      Every visitor signs in at the front desk.

      Visitors wear a badge at all times.
      ## Records
      Sign-in sheets are kept for two years.
      """;

  @Test
  void headingsStartPassagesAndNameTheirSections() {
    var result = new PolicyChunker().chunk("doc-1", "Site rules", TEXT);
    assertThat(result.passages()).extracting(Passage::chunkId).containsExactly("policy:doc-1#1", "policy:doc-1#2");
    assertThat(result.passages()).extracting(Passage::section).containsExactly("Visitor rules", "Records");
    assertThat(result.passages().get(0).text())
        .isEqualTo("Every visitor signs in at the front desk.\n\nVisitors wear a badge at all times.");
    assertThat(result.passages()).allSatisfy(p -> assertThat(p.source()).isEqualTo("Site rules"));
    assertThat(result.chunks()).extracting(Chunk::chunkId).containsExactly("policy:doc-1#1", "policy:doc-1#2");
  }

  @Test
  void paragraphsWithoutHeadingsAreGatheredUpToTheWordLimit() {
    var result = new PolicyChunker(new Chunker(), 6, 500).chunk("doc-2", "Notes", "one two three\n\nfour five six\n\nseven");
    assertThat(result.passages()).extracting(Passage::text).containsExactly("one two three\n\nfour five six", "seven");
    assertThat(result.passages()).extracting(Passage::section).containsExactly("Notes, part 1", "Notes, part 2");
  }

  @Test
  void aLongPassageIsSplitIntoWindowsThatKeepItsPassageId() {
    String para = IntStream.rangeClosed(1, 30).mapToObj(i -> "w" + i).collect(Collectors.joining(" "));
    var result = new PolicyChunker(new Chunker(10, 2), 10, 500).chunk("doc-3", "Long", para);
    assertThat(result.passages()).singleElement().satisfies(p -> assertThat(p.chunkId()).isEqualTo("policy:doc-3#1"));
    assertThat(result.chunks()).hasSizeGreaterThan(1)
        .allSatisfy(c -> assertThat(c.passageId()).isEqualTo("policy:doc-3#1"))
        .extracting(Chunk::chunkId).first().isEqualTo("policy:doc-3#1~1");
    // The windows are exactly the shared Chunker's windows.
    assertThat(result.chunks()).isEqualTo(new Chunker(10, 2).chunk(new org.enrollcheck.api.Corpus(result.passages())));
  }

  @Test
  void reindexingTheSameTextGivesTheSameIds() {
    assertThat(new PolicyChunker().chunk("doc-1", "Site rules", TEXT))
        .isEqualTo(new PolicyChunker().chunk("doc-1", "Site rules", TEXT));
  }

  @Test
  void aDocumentWithoutTextHasNoPassages() {
    var result = new PolicyChunker().chunk("doc-4", "Empty", "  \n\n \t\n");
    assertThat(result.passages()).isEmpty();
    assertThat(result.chunks()).isEmpty();
    assertThat(new PolicyChunker().chunk("doc-4", "Empty", "## Only a heading\n").passages()).isEmpty();
  }

  @Test
  void moreThanTheLimitIsRefusedAsAWhole() {
    String text = IntStream.rangeClosed(1, 4).mapToObj(i -> "## S" + i + "\ntext " + i).collect(Collectors.joining("\n"));
    assertThat(new PolicyChunker(new Chunker(), 180, 4).chunk("doc-5", "T", text).passages()).hasSize(4);
    assertThatThrownBy(() -> new PolicyChunker(new Chunker(), 180, 3).chunk("doc-5", "T", text))
        .isInstanceOf(PolicyChunker.TooManyPassages.class)
        .hasMessage("The document has more than 3 passages.");
  }

  @Test
  void aDocumentIdThatCouldForgeAnIdIsRefused() {
    assertThatThrownBy(() -> new PolicyChunker().chunk("doc#1", "T", "text")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PolicyChunker().chunk("", "T", "text")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theScopeComesFromTheId() {
    assertThat(PassageScope.of("policy:doc-1#1")).isEqualTo(PassageScope.ORG);
    assertThat(PassageScope.of("permit-rules#section-1-identity")).isEqualTo(PassageScope.SHARED);
    assertThat(PassageScope.documentIdOf("policy:doc-1#2~3")).isEqualTo("doc-1");
  }
}
