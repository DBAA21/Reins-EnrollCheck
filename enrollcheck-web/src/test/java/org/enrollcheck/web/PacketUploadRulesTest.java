package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.approval.AutoRejectApprover;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * UI-02 and FR-01 in detail, without Spring: small limits (1000 bytes per file, 2500 per packet), zips, odd names,
 * and how a review's end is recorded. The LLM never answers, so no review here ever finishes on its own.
 */
class PacketUploadRulesTest {

  @TempDir Path data;

  private ReviewService reviews;
  private PacketRepository store;
  private PacketService packets;

  private static final Map<String, String> APPLICANT =
      Map.of("applicantName", "Riley Sample", "residency", "local", "email", "riley@example.org");

  @BeforeEach
  void start() {
    var web = new WebSettings(data, "fake", List.of(".pdf", ".txt", ".md", ".zip"), 1000, 2500);
    LlmClient silent = new LlmClient() {
      @Override
      public CompletionStage<LlmResponse> complete(LlmRequest request) {
        return new CompletableFuture<>();
      }

      @Override
      public String model() {
        return "silent-fake";
      }
    };
    reviews = new ReviewService(web, PluginRegistry.fromClasspath(), silent, new AutoRejectApprover());
    store = TestRepos.repository(web, new org.enrollcheck.core.store.InMemoryPacketData());
    packets = new PacketService(reviews, store, web);
  }

  @AfterEach
  void stop() throws Exception {
    packets.destroy();
    reviews.destroy();
  }

  private static PacketService.Upload text(String name, int bytes) {
    return new PacketService.Upload(name, "x".repeat(bytes).getBytes(StandardCharsets.UTF_8));
  }

  private static PacketService.Upload zip(String name, Map<String, byte[]> entries) throws Exception {
    var out = new ByteArrayOutputStream();
    try (var z = new ZipOutputStream(out)) {
      for (var e : entries.entrySet()) {
        z.putNextEntry(new ZipEntry(e.getKey()));
        z.write(e.getValue());
        z.closeEntry();
      }
    }
    return new PacketService.Upload(name, out.toByteArray());
  }

  private static byte[] bytes(int n) {
    return "y".repeat(n).getBytes(StandardCharsets.UTF_8);
  }

  private List<String> refused(Map<String, String> types, PacketService.Upload... files) {
    var before = store.packets(TestRepos.ORG).size();
    var e = org.assertj.core.api.Assertions.catchThrowableOfType(UploadException.class,
        () -> packets.create(TestRepos.ORG, "library-card", APPLICANT, types, List.of(files)));
    assertThat(e).as("the upload should be refused").isNotNull();
    assertThat(store.packets(TestRepos.ORG)).hasSize(before);
    return e.problems();
  }

  @Test
  void aZipIsUnpackedIntoItsDocumentsAndJunkIsSkipped() throws Exception {
    var entries = new LinkedHashMap<String, byte[]>();
    entries.put("form.md", bytes(100));
    entries.put("folder/proof.txt", bytes(100));
    entries.put("__MACOSX/._form.md", bytes(10));
    entries.put(".DS_Store", bytes(10));
    entries.put("../../escape.txt", bytes(50));
    var created = packets.create(TestRepos.ORG, "library-card", APPLICANT,
        Map.of("form.md", "application_form", "proof.txt", "proof_of_address", "escape.txt", "proof_of_address"),
        List.of(zip("packet.zip", entries)));
    assertThat(created.documents()).extracting(StoredPacket.StoredDocument::fileName)
        .containsExactly("form.md", "proof.txt", "escape.txt");
    // DS-07, TI-03: the files are in the FileStore, under the organization, with safe stored names.
    assertThat(created.documents()).extracting(StoredPacket.StoredDocument::fileKey).containsExactly(
        "packets/" + created.packetId() + "/01-form.md", "packets/" + created.packetId() + "/02-proof.txt",
        "packets/" + created.packetId() + "/03-escape.txt");
    try (var files = Files.list(data.resolve(TestRepos.ORG.toString()).resolve("packets").resolve(created.packetId()))) {
      assertThat(files.map(f -> f.getFileName().toString()).sorted())
          .containsExactly("01-form.md", "02-proof.txt", "03-escape.txt");
    }
  }

  @Test
  void zipsThatAreNestedUnreadableTooBigOrTooManyAreRefused() throws Exception {
    assertThat(refused(Map.of(), zip("a.zip", Map.of("inner.zip", bytes(10)))))
        .containsExactly("inner.zip in a.zip can't be used: only PDF, TXT and MD files are read.");
    assertThat(refused(Map.of(), new PacketService.Upload("broken.zip", bytes(20))))
        .anyMatch(p -> p.equals("broken.zip is not a readable zip file.") || p.startsWith("Add at least one"));
    assertThat(refused(Map.of("big.txt", "proof_of_address"), zip("a.zip", Map.of("big.txt", bytes(1001)))))
        .containsExactly("big.txt in a.zip is too large: the limit is 1 KB per file.");
    var unpacked = new LinkedHashMap<String, byte[]>();
    for (int i = 0; i < 3; i++) {
      unpacked.put("f" + i + ".txt", bytes(900));
    }
    assertThat(refused(Map.of(), zip("a.zip", unpacked))).contains("The packet is too large: the limit is 2 KB in all.");
    assertThat(refused(Map.of(), zip("a.zip", Map.of("x.txt", bytes(1))), zip("b.zip", Map.of("y.txt", bytes(1)))))
        .containsExactly("Upload one zip at a time, or the files themselves.");
  }

  @Test
  void fileAndPacketLimitsAreEnforced() {
    assertThat(refused(Map.of("big.txt", "proof_of_address"), text("big.txt", 1001)))
        .containsExactly("big.txt is too large: the limit is 1 KB per file.");
    assertThat(refused(Map.of("a.txt", "proof_of_address", "b.txt", "proof_of_address", "c.txt", "proof_of_address"),
        text("a.txt", 900), text("b.txt", 900), text("c.txt", 900)))
        .containsExactly("The packet is too large: the limit is 2 KB in all.");
  }

  @Test
  void oddNamesAreCleanedOrRefusedPlainly() {
    // A control character is dropped from the name, so a type given for the raw name names no uploaded file.
    assertThat(refused(Map.of("a\u0000b.txt", "proof_of_address"), text("a\u0000b.txt", 10)))
        .containsExactly("A document type was chosen for a\u0000b.txt, but no file of that name was uploaded.");
    assertThat(refused(Map.of("x.txt", "proof_of_address"), text("x.txt", 10), text("dir/x.txt", 10)))
        .containsExactly("Two files are named x.txt. Rename one so each can get its own type.");
    assertThat(refused(Map.of("x.txt", "proof_of_address", "y.txt", "proof_of_address"), text("x.txt", 10)))
        .containsExactly("A document type was chosen for y.txt, but no file of that name was uploaded.");
  }

  @Test
  void theEndOfAReviewIsRecordedInPlainWords() {
    var created = packets.create(TestRepos.ORG, "library-card", APPLICANT, Map.of("x.txt", "proof_of_address"), List.of(text("x.txt", 10)));

    packets.finish(created, null, new java.util.concurrent.TimeoutException("Ask timed out on [Actor[akka://x]]"));
    assertThat(store.find(TestRepos.ORG, created.packetId()).orElseThrow().error()).isEqualTo(PacketService.STOPPED);

    packets.finish(created, new ReviewSupervisor.Rejected("session abc: see the logs and its trajectory"), null);
    var p = store.find(TestRepos.ORG, created.packetId()).orElseThrow();
    assertThat(p.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(p.error()).isEqualTo(PacketService.NOT_STARTED);
  }

  @Test
  void aReviewStillRunningAtShutdownEndsFailedNotReviewing() throws Exception {
    var created = packets.create(TestRepos.ORG, "library-card", APPLICANT, Map.of("x.txt", "proof_of_address"), List.of(text("x.txt", 10)));
    assertThat(store.find(TestRepos.ORG, created.packetId()).orElseThrow().status()).isEqualTo(PacketStatus.REVIEWING);

    packets.destroy();

    var p = store.find(TestRepos.ORG, created.packetId()).orElseThrow();
    assertThat(p.status()).isEqualTo(PacketStatus.FAILED);
    assertThat(p.error()).isEqualTo(PacketService.SERVER_STOPPED);
  }

  @Test
  void aZipWithTooManyFilesIsRefused() throws Exception {
    var roomy = new WebSettings(data.resolve("roomy"), "fake", List.of(".pdf", ".txt", ".md", ".zip"), 1_000_000, 2_500_000);
    var roomyStore = TestRepos.repository(roomy, new org.enrollcheck.core.store.InMemoryPacketData());
    var service = new PacketService(reviews, roomyStore, roomy);
    var many = new LinkedHashMap<String, byte[]>();
    for (int i = 0; i < PacketService.MAX_ZIP_ENTRIES + 1; i++) {
      many.put("f" + i + ".txt", bytes(1));
    }
    var e = org.assertj.core.api.Assertions.catchThrowableOfType(UploadException.class,
        () -> service.create(TestRepos.ORG, "library-card", APPLICANT, Map.of(), List.of(zip("many.zip", many))));
    assertThat(e.problems()).contains("many.zip holds too many files: the limit is 200.");
    assertThat(roomyStore.packets(TestRepos.ORG)).isEmpty();
    service.destroy();
  }
  // ---- DR-13: type by content, and the scan hook

  @Test
  void aRenamedExecutableIsRefused() {
    byte[] windows = {'M', 'Z', (byte) 0x90, 0, 3, 0};
    byte[] linux = {0x7F, 'E', 'L', 'F', 2, 1, 1};
    assertThat(refused(Map.of(), new PacketService.Upload("form.pdf", windows)))
        .containsExactly("form.pdf can't be used: it is a program, not a document.");
    assertThat(refused(Map.of(), new PacketService.Upload("notes.md", linux)))
        .containsExactly("notes.md can't be used: it is a program, not a document.");
  }

  @Test
  void textThatStartsWithMzIsStillText() throws Exception {
    var created = packets.create(TestRepos.ORG, "library-card", APPLICANT, Map.of("form.md", "application_form"),
        List.of(new PacketService.Upload("form.md", "MZURI Holdings application\n".getBytes(StandardCharsets.UTF_8))));
    assertThat(created.documents()).hasSize(1);
  }

  @Test
  void anAcceptedTypeTheContentCheckDoesNotKnowIsRefusedAtStart() {
    assertThatThrownBy(() -> new WebSettings(data, "fake", List.of(".pdf", ".png"), 1000, 2500))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(".png");
  }

  @Test
  void aPdfIsCheckedByItsContent() {
    assertThat(refused(Map.of(), new PacketService.Upload("scan.pdf", bytes(50))))
        .containsExactly("scan.pdf can't be used: it is named .pdf but is not a PDF file.");
  }

  @Test
  void textMustBeUtf8WithoutNulBytes() {
    byte[] latin1 = {'c', 'a', 'f', (byte) 0xE9};
    byte[] nul = {'a', 0, 'b'};
    assertThat(refused(Map.of(), new PacketService.Upload("a.txt", latin1)))
        .containsExactly("a.txt can't be used: it is not plain text. Save it as UTF-8 text, or upload a PDF.");
    assertThat(refused(Map.of(), new PacketService.Upload("b.md", nul)))
        .containsExactly("b.md can't be used: it is not plain text. Save it as UTF-8 text, or upload a PDF.");
  }

  @Test
  void anExecutableInsideAZipIsRefused() throws Exception {
    var entries = new LinkedHashMap<String, byte[]>();
    entries.put("form.md", bytes(100));
    entries.put("proof.pdf", new byte[] {'M', 'Z', 0, 0});
    assertThat(refused(Map.of(), zip("packet.zip", entries)))
        .containsExactly("proof.pdf in packet.zip can't be used: it is a program, not a document.");
  }

  @Test
  void theScanHookIsCalledOnEveryUploadAndCanRefuse() throws Exception {
    var web = new WebSettings(data.resolve("scan"), "fake", List.of(".pdf", ".txt", ".md", ".zip"), 1000, 2500);
    List<String> scanned = new java.util.concurrent.CopyOnWriteArrayList<>();
    UploadScanner scanner = (name, content) -> {
      scanned.add(name);
      return name.startsWith("bad") ? java.util.Optional.of(name + " was refused by the scanner.")
          : java.util.Optional.empty();
    };
    var scanning = new PacketService(reviews, store, web, new PacketProgress(), new WebApprover(), null,
        java.time.Clock.systemUTC(), scanner);
    try {
      var entries = new LinkedHashMap<String, byte[]>();
      entries.put("proof.txt", bytes(100));
      var created = scanning.create(TestRepos.ORG, "library-card", APPLICANT,
          Map.of("form.md", "application_form", "proof.txt", "proof_of_address"),
          List.of(text("form.md", 100), zip("more.zip", entries)));
      assertThat(created.documents()).hasSize(2);
      assertThat(scanned).containsExactly("form.md", "more.zip", "proof.txt in more.zip");

      var e = org.assertj.core.api.Assertions.catchThrowableOfType(UploadException.class,
          () -> scanning.create(TestRepos.ORG, "library-card", APPLICANT, Map.of(), List.of(text("bad.md", 10))));
      assertThat(e.problems()).containsExactly("bad.md was refused by the scanner.");
    } finally {
      scanning.destroy();
    }
  }
}
