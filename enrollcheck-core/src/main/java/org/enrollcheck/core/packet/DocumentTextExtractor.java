package org.enrollcheck.core.packet;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.enrollcheck.core.model.Page;

/** Extracts text per page from one document file (FR-04). Runs outside actor code. */
public interface DocumentTextExtractor {
  List<Page> extract(Path file) throws IOException;
}
