package org.enrollcheck.core.packet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.model.Page;

/** TXT and MD files. A form feed ({@code \f}) starts a new page; otherwise the file is one page. */
public final class PlainTextExtractor implements DocumentTextExtractor {

  @Override
  public List<Page> extract(Path file) throws IOException {
    String text = Files.readString(file, StandardCharsets.UTF_8);
    String[] parts = text.split("\f", -1);
    List<Page> pages = new ArrayList<>(parts.length);
    for (int i = 0; i < parts.length; i++) {
      pages.add(new Page(i + 1, parts[i]));
    }
    return pages;
  }
}
