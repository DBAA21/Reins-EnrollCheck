package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.IOException;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyPassage;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * KL-01, KL-02, DR-12: an Org admin's own organization knowledge (Org admin only, AC-04; the organization always from
 * the session, TI-02). Shapes follow the frontend's {@code KnowledgeDoc} and {@code OrgPassage}.
 */
@RestController
@RequestMapping("/api/admin/knowledge")
public class KnowledgeController {

  /** The frontend's KnowledgeDoc: status is QUEUED, INDEXING, READY or FAILED; error only when FAILED. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record KnowledgeDoc(String documentId, String pluginId, String fileName, long sizeBytes, Instant uploadedAt,
      String uploadedBy, String status, @JsonInclude(JsonInclude.Include.ALWAYS) Integer passageCount, String error) {}

  /** The frontend's OrgPassage: one READY passage, with a short preview. */
  public record OrgPassage(String chunkId, String documentId, String fileName, String sectionLabel, String preview) {}

  static final int PREVIEW_CHARS = 200;

  private final KnowledgeService knowledge;
  private final KnowledgeRepository repository;
  private final ReviewService reviews;

  public KnowledgeController(KnowledgeService knowledge, KnowledgeRepository repository, ReviewService reviews) {
    this.knowledge = knowledge;
    this.repository = repository;
    this.reviews = reviews;
  }

  @GetMapping
  public List<KnowledgeDoc> list(Principal principal) {
    return repository.list(CurrentOrg.of(principal)).stream().map(KnowledgeController::view).toList();
  }

  /** DR-12: answers at once with the QUEUED documents; indexing runs in the background. */
  @PostMapping(consumes = "multipart/form-data")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public List<KnowledgeDoc> upload(@RequestParam(name = "pluginId", required = false) String pluginId,
      @RequestParam(name = "files", required = false) List<MultipartFile> files, Principal principal)
      throws IOException {
    var orgId = CurrentOrg.of(principal);
    List<KnowledgeService.Upload> uploads = new ArrayList<>();
    for (MultipartFile f : files == null ? List.<MultipartFile>of() : files) {
      uploads.add(new KnowledgeService.Upload(f.getOriginalFilename(), f.getBytes()));
    }
    return knowledge.upload(orgId, SignedInUser.nameOf(principal), pluginId, uploads).stream()
        .map(KnowledgeController::view).toList();
  }

  /** KL-02: hidden at once, never searched again; another organization's document is not found. */
  @DeleteMapping("/{documentId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable("documentId") String documentId, Principal principal) {
    if (!knowledge.remove(CurrentOrg.of(principal), documentId)) {
      throw new NotFoundException("There is no policy document " + documentId + ".");
    }
  }

  @GetMapping("/passages")
  public List<OrgPassage> passages(@RequestParam(name = "pluginId", required = false) String pluginId,
      Principal principal) {
    if (pluginId == null || reviews.registry().find(pluginId).isEmpty()) {
      throw new NotFoundException("There is no installed checklist " + pluginId + ".");
    }
    return repository.readyPassages(CurrentOrg.of(principal), pluginId).stream().map(KnowledgeController::passage)
        .toList();
  }

  static KnowledgeDoc view(PolicyDocument d) {
    return new KnowledgeDoc(d.id().toString(), d.pluginId(), d.fileName(), d.sizeBytes(), d.uploadedAt(),
        d.uploadedBy(), d.status().name(), d.passageCount(),
        d.status() == PolicyDocument.Status.FAILED ? d.error() : null);
  }

  static OrgPassage passage(PolicyPassage p) {
    String text = p.passage().text().replaceAll("\\s+", " ").strip();
    String preview = text.length() <= PREVIEW_CHARS ? text : text.substring(0, PREVIEW_CHARS).strip() + "…";
    return new OrgPassage(p.passage().chunkId(), p.documentId().toString(), p.fileName(), p.passage().section(),
        preview);
  }
}
