package org.enrollcheck.web;

import java.util.Optional;

/**
 * DR-13: where malware scanning plugs in later. It is called for every uploaded file, and for every file inside an
 * uploaded zip, before anything is stored. v1 is {@link #NONE}, which accepts everything.
 */
@FunctionalInterface
public interface UploadScanner {

  /** Accepts every file. */
  UploadScanner NONE = (fileName, content) -> Optional.empty();

  /** Empty when the file may be used; otherwise the plain reason shown to staff. Must not log the content. */
  Optional<String> scan(String fileName, byte[] content);
}
