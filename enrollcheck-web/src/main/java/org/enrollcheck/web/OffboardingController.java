package org.enrollcheck.web;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.enrollcheck.core.offboarding.OffboardingJob;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * DR-16 (line O, minimal): platform admins only (AC-04; {@code /api/platform/**}). The organization is named by its
 * exact name, typed as confirmation, never by an id from the client (TI-02). The views hold the job's state and
 * counts only, no organization data (TI-07).
 */
@RestController
@RequestMapping("/api/platform/organizations")
public class OffboardingController {

  /** {@code organizationName}: the organization's exact name, as confirmation. */
  public record DeleteOrganization(String organizationName) {}

  public record UsageMonth(String month, long reviews, long llmCalls, long inputTokens, long outputTokens) {}

  /** A deletion and, once DONE, its record. */
  public record DeletionView(String jobId, String orgId, String state, String step, int attempts,
      Instant requestedAt, Instant updatedAt, Instant finishedAt, String lastError, Map<String, Long> counts,
      List<UsageMonth> usage) {

    static DeletionView of(OffboardingJob j) {
      return new DeletionView(j.jobId().toString(), j.orgId().toString(), j.state().name(), j.step().name(),
          j.attempts(), j.requestedAt(), j.updatedAt(), j.finishedAt(), j.lastError(), j.counts(),
          j.usage().stream().map(u -> new UsageMonth(u.month().toString(), u.reviews(), u.llmCalls(),
              u.inputTokens(), u.outputTokens())).toList());
    }
  }

  private final OffboardingService service;

  public OffboardingController(OffboardingService service) {
    this.service = service;
  }

  @PostMapping("/delete")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public DeletionView delete(@RequestBody(required = false) DeleteOrganization body, Principal principal) {
    var admin = CurrentOrg.user(principal);
    return DeletionView.of(service.request(body == null ? null : body.organizationName(), admin.userId()));
  }

  @GetMapping("/deletions")
  public List<DeletionView> deletions() {
    return service.jobs().stream().map(DeletionView::of).toList();
  }

  @GetMapping("/deletions/{jobId}")
  public DeletionView deletion(@PathVariable("jobId") String jobId) {
    return service.job(uuid(jobId)).map(DeletionView::of)
        .orElseThrow(() -> new NotFoundException("There is no such deletion."));
  }

  @PostMapping("/deletions/{jobId}/retry")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public DeletionView retry(@PathVariable("jobId") String jobId) {
    return DeletionView.of(service.retry(uuid(jobId)));
  }

  private static UUID uuid(String id) {
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      throw new NotFoundException("There is no such deletion.");
    }
  }
}
