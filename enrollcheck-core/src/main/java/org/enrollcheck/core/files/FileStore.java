package org.enrollcheck.core.files;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Where uploaded files live (requirements DS-07, TI-03; DECISIONS "File storage behind an interface"). Every file
 * belongs to one organization and is addressed by {@code orgId} plus a key such as {@code packets/p-1/02-form.pdf}.
 * v1 ships {@link LocalFileStore}; a later S3 store implements the same interface, so moving to AWS is one class plus
 * configuration.
 *
 * <p>Calls block (disk or network): actors call them on the blocking dispatcher (NFR-05).
 */
public interface FileStore {

  /** Writes the file, replacing any file under the same key. */
  void put(String orgId, String key, byte[] content);

  /** The file's content, or empty when there is none. */
  Optional<byte[]> get(String orgId, String key);

  /** Removes the file; answers whether there was one. */
  boolean delete(String orgId, String key);

  /** Letters, digits, dot, dash and underscore. */
  Pattern ORG_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

  /** Segments of {@link #ORG_ID} characters separated by single slashes; no {@code .} or {@code ..} segments. */
  Pattern KEY = Pattern.compile("[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*");

  /**
   * Checks an organization id and key before any store uses them, so a key can never reach outside its
   * organization: no absolute paths, no {@code ..}, no empty segments. The same rules hold for S3 object keys.
   */
  static void check(String orgId, String key) {
    if (orgId == null || !ORG_ID.matcher(orgId).matches()) {
      throw new IllegalArgumentException("not a valid organization id: " + orgId);
    }
    if (key == null || key.length() > 512 || !KEY.matcher(key).matches()) {
      throw new IllegalArgumentException("not a valid file key: " + key);
    }
    for (String segment : key.split("/")) {
      if (segment.equals(".") || segment.equals("..")) {
        throw new IllegalArgumentException("not a valid file key: " + key);
      }
    }
  }
}
