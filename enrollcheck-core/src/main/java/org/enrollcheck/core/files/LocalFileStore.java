package org.enrollcheck.core.files;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;

/**
 * {@link FileStore} on the local disk: {@code <root>/<orgId>/<key>}. The root comes from the {@code
 * ENROLLCHECK_DATA_DIR} environment variable (default {@code data}). This is the only class that turns a file key
 * into a path. Writes go through a temporary file and an atomic move, so a crash never leaves half a file.
 */
public final class LocalFileStore implements FileStore {

  /** The environment variable naming the root folder. */
  public static final String ROOT_ENV = "ENROLLCHECK_DATA_DIR";

  private final Path root;

  public LocalFileStore(Path root) {
    this.root = root.toAbsolutePath().normalize();
  }

  /** The store under {@code ENROLLCHECK_DATA_DIR}, or {@code ./data} when it is unset. */
  public static LocalFileStore fromEnv(Map<String, String> env) {
    String dir = env.get(ROOT_ENV);
    return new LocalFileStore(Path.of(dir == null || dir.isBlank() ? "data" : dir));
  }

  @Override
  public void put(String orgId, String key, byte[] content) {
    Path file = path(orgId, key);
    try {
      Files.createDirectories(file.getParent());
      Path tmp = Files.createTempFile(file.getParent(), ".put-", ".tmp");
      try {
        Files.write(tmp, content);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Can't write file " + key + " of organization " + orgId, e);
    }
  }

  @Override
  public Optional<byte[]> get(String orgId, String key) {
    Path file = path(orgId, key);
    try {
      return Files.isRegularFile(file) ? Optional.of(Files.readAllBytes(file)) : Optional.empty();
    } catch (NoSuchFileException e) {
      return Optional.empty();
    } catch (IOException e) {
      throw new UncheckedIOException("Can't read file " + key + " of organization " + orgId, e);
    }
  }

  @Override
  public boolean delete(String orgId, String key) {
    try {
      return Files.deleteIfExists(path(orgId, key));
    } catch (IOException e) {
      throw new UncheckedIOException("Can't delete file " + key + " of organization " + orgId, e);
    }
  }

  @Override
  public java.util.List<String> list(String orgId) {
    Path org = orgFolder(orgId);
    if (!Files.isDirectory(org, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
      return java.util.List.of();
    }
    try (var walk = Files.walk(org)) {
      return walk.filter(p -> !Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS))
          .map(p -> org.relativize(p).toString().replace('\\', '/')).sorted().toList();
    } catch (IOException e) {
      throw new UncheckedIOException("Can't list the files of organization " + orgId, e);
    }
  }

  @Override
  public int deleteAll(String orgId) {
    Path org = orgFolder(orgId);
    if (!Files.exists(org, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
      return 0;
    }
    int files = 0;
    // Deepest paths first. Walking doesn't follow links: a link is removed itself, never what it points at.
    try (var walk = Files.walk(org)) {
      for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
        boolean dir = Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS);
        Files.delete(p);
        if (!dir) {
          files++;
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Can't delete the files of organization " + orgId, e);
    }
    return files;
  }

  @Override
  public int pruneEmpty(String orgId, String folderKey) {
    Path org = orgFolder(orgId);
    Path dir = path(orgId, folderKey);
    int removed = 0;
    try {
      while (dir.startsWith(org) && Files.isDirectory(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
        try (var entries = Files.list(dir)) {
          if (entries.findAny().isPresent()) {
            break;
          }
        }
        Files.delete(dir);
        removed++;
        if (dir.equals(org)) {
          break;
        }
        dir = dir.getParent();
      }
    } catch (java.nio.file.DirectoryNotEmptyException | NoSuchFileException e) {
      // a file arrived, or the folder went, meanwhile: nothing more to prune
    } catch (IOException e) {
      throw new UncheckedIOException("Can't remove an empty folder of organization " + orgId, e);
    }
    return removed;
  }

  /** The organization's own folder, directly under the root. */
  private Path orgFolder(String orgId) {
    if (orgId == null || !ORG_ID.matcher(orgId).matches() || orgId.equals(".") || orgId.equals("..")) {
      throw new IllegalArgumentException("not a valid organization id: " + orgId);
    }
    Path org = root.resolve(orgId).normalize();
    if (!root.equals(org.getParent())) {
      throw new IllegalArgumentException("not a valid organization id: " + orgId);
    }
    return org;
  }

  private Path path(String orgId, String key) {
    FileStore.check(orgId, key);
    Path org = root.resolve(orgId).normalize();
    Path file = org.resolve(key).normalize();
    if (!file.startsWith(org) || !org.getParent().equals(root)) {
      throw new IllegalArgumentException("not a valid file key: " + key);
    }
    return file;
  }
}
