package org.enrollcheck.web;

import java.io.IOException;
import java.security.Principal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.api.SensitiveKind;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.Page;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * The document viewer (SPEC section 4, "Document viewer"; DESIGN.md pattern b.4): a document's pages with the
 * evidence quotes to highlight and the sensitive values to hide (FR-29), and the original file.
 */
@RestController
public class DocumentController {

  private final PacketRepository store;
  private final ReviewService reviews;

  public DocumentController(PacketRepository store, ReviewService reviews) {
    this.store = store;
    this.reviews = reviews;
  }

  /** An evidence quote of one finding, half-open {@code [start, end)} in the page text. */
  public record Highlight(String findingId, int start, int end) {}

  /**
   * One page as the review read it. {@code sensitive}: ranges the browser hides until a person reveals them (the whole
   * page, kind {@code health}, for a document type with health fields).
   */
  public record PageView(int number, String text, List<Highlight> highlights, List<SensitiveValues.Span> sensitive) {}

  public record DocumentView(String documentId, String typeId, String label, String fileName, List<PageView> pages) {}

  /** What the viewer shows. Highlights come from the report's findings, or the findings so far while one waits. */
  @GetMapping("/api/packets/{packetId}/documents/{documentId}/pages")
  public DocumentView pages(@PathVariable("packetId") String packetId,
      @PathVariable("documentId") String documentId, Principal principal) {
    var orgId = CurrentOrg.of(principal);
    StoredPacket s = packet(orgId, packetId);
    var stored = stored(s, documentId);
    Document doc = store.documents(orgId, packetId).orElseThrow(() -> notFound(packetId, documentId)).documents().stream()
        .filter(d -> d.documentId().equals(documentId)).findFirst().orElseThrow(() -> notFound(packetId, documentId));
    var plugin = reviews.registry().find(s.pluginId());
    SensitiveValues sv = plugin.map(p -> store.sensitive(orgId, packetId, p)).orElse(SensitiveValues.NONE);
    String label = plugin.flatMap(p -> p.requirements().documentType(stored.typeId())).map(t -> t.label())
        .orElse(null);
    List<Finding> findings = shown(store.report(orgId, packetId).map(r -> r.findings())
        .orElse(store.interim(orgId, packetId)), store.annotations(orgId, packetId));
    boolean healthDocument = plugin.map(p -> holdsHealthDetails(p.requirements(), stored.typeId())).orElse(false);
    List<PageView> pages = new ArrayList<>();
    for (Page page : doc.pages()) {
      List<SensitiveValues.Span> hidden = healthDocument && !page.text().isEmpty()
          ? List.of(new SensitiveValues.Span(0, page.text().length(), "health"))
          : sv.spans(page.text());
      pages.add(new PageView(page.number(), page.text(), highlights(findings, documentId, page), hidden));
    }
    return new DocumentView(documentId, stored.typeId(), label, stored.fileName(), pages);
  }

  /** Highlights only for what staff see: not withdrawn by the second check (REJECTED), not dismissed. */
  static List<Finding> shown(List<Finding> findings, List<Annotation> marks) {
    return ApiViews.notDismissed(findings, marks).stream().filter(f -> f.status() != FindingStatus.REJECTED).toList();
  }

  /**
   * Health details can't be matched value by value (dose lists, exemption reasons), so a document of a type the plugin
   * marks as holding health fields is hidden page by page (DESIGN.md pattern g, "Health details hidden"). An untagged
   * document's type isn't known, so in a plugin with any health field it is hidden too.
   */
  static boolean holdsHealthDetails(RequirementSet set, String typeId) {
    java.util.function.Predicate<String> health =
        fld -> set.sensitivity(fld).filter(k -> k == SensitiveKind.HEALTH).isPresent();
    if (Document.UNTAGGED.equals(typeId)) {
      return set.documentTypes().stream().flatMap(t -> t.fields().stream()).anyMatch(health);
    }
    return set.documentType(typeId).map(t -> t.fields().stream().anyMatch(health)).orElse(false);
  }

  static List<Highlight> highlights(List<Finding> findings, String documentId, Page page) {
    List<Highlight> out = new ArrayList<>();
    for (Finding f : findings) {
      for (Evidence e : f.evidence()) {
        if (documentId.equals(e.documentId()) && e.page() != null && e.page() == page.number() && e.quote() != null) {
          QuoteLocator.find(page.text(), e.quote())
              .ifPresent(span -> out.add(new Highlight(f.findingId(), span.start(), span.end())));
        }
      }
    }
    return out;
  }

  /**
   * The original file, under the name staff gave it. It holds every value unmasked, so opening it is logged in the
   * audit log as a reveal under the signed-in user (FR-30), and it opens only once the review has finished.
   */
  @GetMapping("/api/packets/{packetId}/documents/{documentId}")
  public ResponseEntity<byte[]> file(@PathVariable("packetId") String packetId,
      @PathVariable("documentId") String documentId, Principal principal) {
    var orgId = CurrentOrg.of(principal);
    StoredPacket s = packet(orgId, packetId);
    var stored = stored(s, documentId);
    // TI-03: the file is read only through the packet's own organization.
    byte[] content = store.documentBytes(orgId, packetId, documentId).orElseThrow(() -> notFound(packetId, documentId));
    if (store.report(orgId, packetId).isEmpty() || s.sessionId() == null) {
      throw new ConflictException("Wait until the review has finished, then open the original file.");
    }
    if (s.status() == PacketStatus.NEEDS_APPROVAL) {
      // Kept as before hand-off mode: the original opens once the packet's document requests are decided.
      throw new ConflictException("Wait until the document requests are decided, then open the original file.");
    }
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("user", SignedInUser.nameOf(principal));
    payload.put("field", "document:" + documentId);
    payload.put("label", "Original file");
    store.appendToAudit(orgId, s, EventType.VALUE_REVEALED, payload);
    return ResponseEntity.ok()
        .contentType(contentType(stored.fileName()))
        // DR-13: always a download, never rendered by the browser on this site.
        .header(HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(stored.fileName(), StandardCharsets.UTF_8).build().toString())
        .header("X-Content-Type-Options", "nosniff")
        .body(content);
  }

  private static MediaType contentType(String fileName) {
    String name = fileName.toLowerCase(Locale.ROOT);
    if (name.endsWith(".pdf")) {
      return MediaType.APPLICATION_PDF;
    }
    if (name.endsWith(".md")) {
      return new MediaType("text", "markdown", StandardCharsets.UTF_8);
    }
    if (name.endsWith(".txt")) {
      return new MediaType("text", "plain", StandardCharsets.UTF_8);
    }
    return MediaType.APPLICATION_OCTET_STREAM;
  }

  private StoredPacket packet(org.enrollcheck.core.store.OrgId orgId, String packetId) {
    return store.find(orgId, packetId).orElseThrow(() -> new NotFoundException("There is no packet " + packetId + "."));
  }

  private static StoredPacket.StoredDocument stored(StoredPacket s, String documentId) {
    return s.documents().stream().filter(d -> d.documentId().equals(documentId)).findFirst()
        .orElseThrow(() -> notFound(s.packetId(), documentId));
  }

  private static NotFoundException notFound(String packetId, String documentId) {
    return new NotFoundException("Packet " + packetId + " has no document " + documentId + ".");
  }
}
