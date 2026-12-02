package org.enrollcheck.plugin.daycare;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.enrollcheck.core.spi.Passage;
import org.junit.jupiter.api.Test;

/** The regulation corpus: seven verbatim sources, unique stable chunk ids, DC citations into 606 CMR 7.00. */
class DaycareCorpusTest {

  private final DaycarePlugin plugin = new DaycarePlugin();

  @Test
  void everySourceContributesPassagesWithItsPrefix() {
    for (String stem : DaycarePlugin.CORPUS_FILES) {
      assertThat(plugin.corpus().passages()).as(stem).anyMatch(p -> p.chunkId().startsWith(stem + "#"));
    }
    // 494 "## " passages across the seven files; a change here means the corpus was rebuilt.
    assertThat(plugin.corpus().passages()).hasSize(494)
        .allSatisfy(p -> assertThat(p.text()).as(p.chunkId()).isNotBlank());
  }

  @Test
  void chunkIdsAreStableAcrossLoads() {
    assertThat(new DaycarePlugin().corpus().passages()).extracting(Passage::chunkId)
        .containsExactlyElementsOf(plugin.corpus().passages().stream().map(Passage::chunkId).toList());
  }

  @Test
  void requirementsCiteOnly606Cmr7() {
    assertThat(plugin.requirements().requirements()).flatExtracting(r -> r.citations())
        .allSatisfy(c -> assertThat(c).startsWith("eec-606-cmr-7#"));
  }

  @Test
  void theCitedPassagesHoldTheRegulationText() {
    var records = plugin.corpus().passage("eec-606-cmr-7#606-cmr-7-04-7-children-s-records").orElseThrow();
    assertThat(records.section()).isEqualTo("606 CMR 7.04(7) Children’s Records");
    assertThat(records.text()).contains(
        "a written statement from a licensed health care practitioner within one month of admission that indicates "
            + "that the child has had a complete physical examination within one year prior to admission;",
        "the name, address and telephone number of the person to contact in case of emergency when the parent is "
            + "unavailable;");
    var exceptions = plugin.corpus().passage("eec-606-cmr-7#606-cmr-7-04-8-children-s-record-exceptions").orElseThrow();
    assertThat(exceptions.text()).contains("on the grounds that it conflicts with their sincere religious beliefs");
  }

  @Test
  void eachFileNamesItsSource() throws Exception {
    for (String stem : DaycarePlugin.CORPUS_FILES) {
      try (InputStream in = getClass().getClassLoader().getResourceAsStream("daycare-ma/corpus/" + stem + ".md")) {
        String head = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().limit(4).toList().toString();
        assertThat(head).as(stem).contains("Source file:").contains("verbatim");
      }
    }
  }
}
