package org.enrollcheck.core.packet;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.enrollcheck.core.model.Page;

/** Text-based PDFs, one Page per PDF page, using Apache PDFBox (D3). No OCR. */
public final class PdfTextExtractor implements DocumentTextExtractor {

  @Override
  public List<Page> extract(Path file) throws IOException {
    try (PDDocument pdf = Loader.loadPDF(file.toFile())) {
      PDFTextStripper stripper = new PDFTextStripper();
      int count = pdf.getNumberOfPages();
      List<Page> pages = new ArrayList<>(count);
      for (int i = 1; i <= count; i++) {
        stripper.setStartPage(i);
        stripper.setEndPage(i);
        pages.add(new Page(i, stripper.getText(pdf)));
      }
      return pages;
    }
  }
}
