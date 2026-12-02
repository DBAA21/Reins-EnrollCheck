package org.enrollcheck.core.packet;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.enrollcheck.core.testkit.TestPdfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfTextExtractorTest {

  @TempDir Path dir;

  @Test
  void extractsTextPerPage() throws Exception {
    Path f = dir.resolve("form.pdf");
    TestPdfs.write(f, "Holder: Alex Sample", "Signed: Alex Sample");

    var pages = new PdfTextExtractor().extract(f);

    assertThat(pages).hasSize(2);
    assertThat(pages.get(0).number()).isEqualTo(1);
    assertThat(pages.get(0).text()).contains("Holder: Alex Sample");
    assertThat(pages.get(1).text()).contains("Signed: Alex Sample").doesNotContain("Holder");
  }
}
