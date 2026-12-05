package org.enrollcheck.core.packet;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.enrollcheck.api.model.Page;

/** Extracts text per page from one document file (FR-04). Runs outside actor code. */
public interface DocumentTextExtractor {
  List<Page> extract(Path file) throws IOException;

  /** The same from a file's content, for files kept in a FileStore rather than on a local path (DS-07). */
  List<Page> extract(byte[] content) throws IOException;
}
