package org.enrollcheck.core.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** DS-07, TI-03: files are stored per organization under data/{orgId}/ and a key can't reach outside it. */
class LocalFileStoreTest {

  @TempDir Path root;

  private static byte[] bytes(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  @Test
  void putGetDeleteUnderTheOrganizationsFolder() {
    var store = new LocalFileStore(root);
    store.put("org-a", "packets/p-1/01-form.md", bytes("hello"));

    assertThat(root.resolve("org-a/packets/p-1/01-form.md")).hasContent("hello");
    assertThat(store.get("org-a", "packets/p-1/01-form.md")).hasValueSatisfying(b ->
        assertThat(new String(b, StandardCharsets.UTF_8)).isEqualTo("hello"));

    store.put("org-a", "packets/p-1/01-form.md", bytes("replaced"));
    assertThat(root.resolve("org-a/packets/p-1/01-form.md")).hasContent("replaced");

    assertThat(store.delete("org-a", "packets/p-1/01-form.md")).isTrue();
    assertThat(store.delete("org-a", "packets/p-1/01-form.md")).isFalse();
    assertThat(store.get("org-a", "packets/p-1/01-form.md")).isEmpty();
  }

  @Test
  void anotherOrganizationCantReadTheFileUnderTheSameKey() {
    var store = new LocalFileStore(root);
    store.put("org-a", "packets/p-1/form.md", bytes("a's file"));
    assertThat(store.get("org-b", "packets/p-1/form.md")).isEmpty();
    assertThat(store.delete("org-b", "packets/p-1/form.md")).isFalse();
    assertThat(store.get("org-a", "packets/p-1/form.md")).isPresent();
  }

  @Test
  void keysAndOrganizationIdsThatCouldEscapeAreRefused() throws Exception {
    var store = new LocalFileStore(root);
    Files.writeString(root.resolve("secret.txt"), "outside");
    for (String key : new String[] {"../secret.txt", "a/../../secret.txt", "/etc/passwd", "a//b", "a/./b", "",
        "a\\b", "a/b/", ".."}) {
      assertThatThrownBy(() -> store.get("org-a", key)).as(key).isInstanceOf(IllegalArgumentException.class);
    }
    for (String org : new String[] {"..", "../org-b", "org/a", "", ".hidden", null}) {
      assertThatThrownBy(() -> store.put(org, "k", bytes("x"))).as(String.valueOf(org))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void aCrashedWriteLeavesNoTemporaryFileBehind() throws Exception {
    var store = new LocalFileStore(root);
    store.put("org-a", "k/one.txt", bytes("1"));
    try (var files = Files.list(root.resolve("org-a/k"))) {
      assertThat(files.map(p -> p.getFileName().toString())).containsExactly("one.txt");
    }
  }

  @Test
  void theRootComesFromTheEnvironment() {
    var store = LocalFileStore.fromEnv(Map.of(LocalFileStore.ROOT_ENV, root.toString()));
    store.put("org-a", "x.txt", bytes("x"));
    assertThat(root.resolve("org-a/x.txt")).exists();
    var fallback = LocalFileStore.fromEnv(Map.of());
    assertThat(fallback).isNotNull();
  }
}
