package org.enrollcheck.core.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** DR-16: an organization's files go with its folder, temporary files included; another organization's stay. */
class LocalFileStoreDeleteAllTest {

  @TempDir Path root;

  @Test
  void deleteAllRemovesTheFolderWithLeftoversAndNothingElse() throws Exception {
    var store = new LocalFileStore(root);
    store.put("org-a", "packets/p-1/01-form.md", "a".getBytes(StandardCharsets.UTF_8));
    store.put("org-a", "policies/d-1/rules.md", "a".getBytes(StandardCharsets.UTF_8));
    Files.writeString(root.resolve("org-a/packets/p-1/.put-123.tmp"), "half");
    store.put("org-b", "packets/p-1/01-form.md", "b".getBytes(StandardCharsets.UTF_8));
    // A link inside A's folder to B's file: the link goes, B's file stays.
    Files.createSymbolicLink(root.resolve("org-a/link"), root.resolve("org-b/packets/p-1/01-form.md"));

    assertThat(store.list("org-a")).containsExactly("link", "packets/p-1/.put-123.tmp", "packets/p-1/01-form.md",
        "policies/d-1/rules.md");
    assertThat(store.deleteAll("org-a")).isEqualTo(4);
    assertThat(root.resolve("org-a")).doesNotExist();
    assertThat(store.list("org-a")).isEmpty();
    assertThat(store.deleteAll("org-a")).as("again: nothing to do").isZero();
    assertThat(root.resolve("org-b/packets/p-1/01-form.md")).hasContent("b");
    assertThat(store.list("org-b")).containsExactly("packets/p-1/01-form.md");
  }

  @Test
  void anOrganizationIdCantReachOutsideTheRoot() {
    var store = new LocalFileStore(root);
    for (String bad : new String[] {"..", ".", "", "a/b", "../x", "/tmp"}) {
      assertThatThrownBy(() -> store.deleteAll(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> store.list(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
    }
  }

  /** Finding 5: an upload that lost the race leaves no empty folders; a folder with a file stays. */
  @Test
  void pruneEmptyRemovesOnlyEmptyFoldersUpToTheOrganization() throws Exception {
    var store = new LocalFileStore(root);
    store.put("org-a", "packets/p-1/01.md", "a".getBytes(StandardCharsets.UTF_8));
    store.delete("org-a", "packets/p-1/01.md");
    store.put("org-b", "packets/p-1/01.md", "b".getBytes(StandardCharsets.UTF_8));
    store.put("org-b", "packets/p-2/01.md", "b".getBytes(StandardCharsets.UTF_8));
    store.delete("org-b", "packets/p-2/01.md");

    assertThat(store.pruneEmpty("org-a", "packets/p-1")).isEqualTo(3);
    assertThat(root.resolve("org-a")).doesNotExist();
    assertThat(store.pruneEmpty("org-b", "packets/p-2")).as("stops at a folder with a file").isEqualTo(1);
    assertThat(root.resolve("org-b/packets/p-1/01.md")).hasContent("b");
    assertThat(store.pruneEmpty("org-b", "packets/p-1")).as("not empty").isZero();
    assertThat(store.pruneEmpty("org-a", "packets/none")).as("already gone").isZero();
  }
}
