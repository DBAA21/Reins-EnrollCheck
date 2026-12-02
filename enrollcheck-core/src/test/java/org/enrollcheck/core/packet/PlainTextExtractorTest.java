package org.enrollcheck.core.packet;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlainTextExtractorTest {

  @TempDir Path dir;

  @Test
  void formFeedSplitsPages() throws Exception {
    Path f = dir.resolve("a.txt");
    Files.writeString(f, "page one\fpage two\fpage three");
    var pages = new PlainTextExtractor().extract(f);
    assertThat(pages).extracting(p -> p.number()).containsExactly(1, 2, 3);
    assertThat(pages.get(1).text()).isEqualTo("page two");
  }

  @Test
  void withoutFormFeedTheFileIsOnePage() throws Exception {
    Path f = dir.resolve("a.md");
    Files.writeString(f, "# Title\nbody");
    var pages = new PlainTextExtractor().extract(f);
    assertThat(pages).hasSize(1);
    assertThat(pages.get(0).text()).isEqualTo("# Title\nbody");
  }
}
