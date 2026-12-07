package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.core.knowledge.IngestStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * KL-06: the installed checklists and whether their shared regulations are in the knowledge store (platform admin
 * only, AC-04). Shared data only: no organization's documents or counts (TI-07).
 */
@RestController
public class PlatformPluginController {

  /** {@code status}: READY when the shared regulations are there, NOT_INGESTED otherwise (run the ingest command). */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Ingest(String status, @JsonInclude(JsonInclude.Include.ALWAYS) Instant finishedAt, String error) {}

  /** The frontend's PlatformPlugin. {@code version}: the plugin jar's Implementation-Version, or "dev". */
  public record PlatformPlugin(String pluginId, String displayName, String version, long sharedPassageCount,
      Ingest ingest) {}

  static final String UNAVAILABLE = "The knowledge store could not be reached.";

  private final ReviewService reviews;
  private final KnowledgeBackend knowledge;

  public PlatformPluginController(ReviewService reviews, KnowledgeBackend knowledge) {
    this.reviews = reviews;
    this.knowledge = knowledge;
  }

  @GetMapping("/api/platform/plugins")
  public List<PlatformPlugin> plugins() {
    return reviews.registry().ids().stream().sorted(Comparator.naturalOrder())
        .map(id -> view(reviews.registry().find(id).orElseThrow())).toList();
  }

  private PlatformPlugin view(EnrollCheckPlugin p) {
    IngestStatus status;
    try {
      status = knowledge.ingest().apply(p);
    } catch (RuntimeException e) {
      return new PlatformPlugin(p.id(), p.requirements().displayName(), version(p), 0,
          new Ingest("FAILED", null, UNAVAILABLE));
    }
    // The ingest command keeps no record of when it ran; finishedAt stays null until it does.
    return new PlatformPlugin(p.id(), p.requirements().displayName(), version(p), status.passages(),
        new Ingest(status.ingested() ? "READY" : "NOT_INGESTED", null, null));
  }

  static String version(EnrollCheckPlugin p) {
    String v = p.getClass().getPackage() == null ? null : p.getClass().getPackage().getImplementationVersion();
    return v == null || v.isBlank() ? "dev" : v;
  }
}
