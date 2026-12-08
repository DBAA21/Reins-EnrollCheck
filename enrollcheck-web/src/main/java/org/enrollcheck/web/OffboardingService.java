package org.enrollcheck.web;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Props;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.actors.OffboardingActor;
import org.enrollcheck.core.files.FileStore;
import org.enrollcheck.core.llm.ModelResolver;
import org.enrollcheck.core.offboarding.OffboardingHooks;
import org.enrollcheck.core.offboarding.OffboardingJob;
import org.enrollcheck.core.offboarding.OffboardingSettings;
import org.enrollcheck.core.offboarding.OffboardingStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Organization;
import org.enrollcheck.core.store.OrganizationStore;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * DR-16 (line O, minimal): a platform admin deletes one organization. The request locks it at once (DELETING: its
 * users can't sign in, their sessions end, new work is refused, its reviews and approval timers stop, its caches are
 * dropped) and queues the job; the {@link OffboardingActor} then removes every node, file and row of it in the
 * background. The organization is named by its exact name, typed as confirmation; its id never comes from the
 * client (TI-02).
 */
@Component
public class OffboardingService implements DisposableBean {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OffboardingService.class);

  static final String TYPE_EXACT_NAME = "Type the organization's name exactly as it is shown.";
  static final String ALREADY_DELETING = "This organization is already being deleted.";
  static final String NOT_FAILED = "Only a failed deletion can be retried.";

  private final OffboardingStore store;
  private final OrganizationStore orgs;
  private final ReviewService reviews;
  private final ModelResolver models;
  private final PacketRepository packets;
  private final PacketProgress progress;
  private final Clock clock;
  private final OffboardingSettings settings;
  private final ActorRef<OffboardingActor.Command> actor;

  public OffboardingService(OffboardingStore store, OrganizationStore orgs, ReviewService reviews,
      KnowledgeBackend backend, FileStore files, SignInLimiter limiter, ModelResolver models,
      PacketRepository packets, PacketProgress progress, Clock clock,
      @Value("${enrollcheck.web.offboarding.drain-timeout:30s}") Duration drainTimeout,
      @Value("${enrollcheck.web.offboarding.poll-interval:30s}") Duration pollInterval,
      @Value("${enrollcheck.web.offboarding.stale-claim-after:15m}") Duration staleClaimAfter,
      @Value("${enrollcheck.web.offboarding.retry-delay:5s}") Duration retryDelay,
      @Value("${enrollcheck.web.offboarding.max-attempts:5}") int maxAttempts,
      @Value("${enrollcheck.web.offboarding.graph-batch:1000}") int graphBatch,
      @Value("${enrollcheck.web.offboarding.step-timeout:10m}") Duration stepTimeout,
      @Value("${enrollcheck.web.offboarding.settle-delay:}") Duration settleDelay) {
    this.store = store;
    this.orgs = orgs;
    this.reviews = reviews;
    this.models = models;
    this.packets = packets;
    this.progress = progress;
    this.clock = clock;
    // An indexing attempt may write until its index timeout; a stopped review's graph load until its retriever
    // timeout. SETTLE waits longer than either (unless set), then sweeps nodes and files once more.
    Duration indexTimeout = reviews.knowledgeSettings().indexTimeout();
    Duration retriever = reviews.settings().retrieverTimeout();
    Duration longest = indexTimeout.compareTo(retriever) > 0 ? indexTimeout : retriever;
    this.settings = new OffboardingSettings(drainTimeout, pollInterval, staleClaimAfter, retryDelay, maxAttempts,
        graphBatch, stepTimeout, indexTimeout, settleDelay != null ? settleDelay : longest.plusMinutes(1));
    this.actor = reviews.actorSystem().systemActorOf(OffboardingActor.create(store, backend.graph(), files,
        hooks(), limiter::accountKey, settings, clock), "offboarding", Props.empty());
  }

  private OffboardingHooks hooks() {
    return new OffboardingHooks() {
      @Override
      public CompletionStage<?> drain(OrgId orgId) {
        return reviews.stopOrganization(orgId, settings.drainTimeout());
      }

      @Override
      public void evict(OrgId orgId) {
        OffboardingService.this.evict(orgId);
      }
    };
  }

  /** Drops what the web app and the model resolver cache for the organization. Blocking (reads its packet ids). */
  void evict(OrgId orgId) {
    models.evict(orgId);
    packets.evict(orgId);
    progress.forget(packets.packets(orgId).stream().map(StoredPacket::packetId).toList());
  }

  /**
   * Locks the organization with exactly this name and queues its deletion.
   *
   * @throws InvalidInputException when no organization has exactly this name (case included)
   * @throws ConflictException when it is already being deleted
   */
  public OffboardingJob request(String typedName, UUID platformAdmin) {
    Organization target = typedName == null ? null
        : orgs.all().stream().filter(o -> o.name().equals(typedName)).findFirst().orElse(null);
    if (target == null) {
      throw new InvalidInputException(List.of(TYPE_EXACT_NAME));
    }
    OffboardingJob job;
    try {
      job = store.request(target.orgId(), platformAdmin, clock.instant());
    } catch (OffboardingStore.NotActiveException e) {
      throw new ConflictException(ALREADY_DELETING);
    } catch (OffboardingStore.NotAllowedException e) {
      throw new org.springframework.security.access.AccessDeniedException("Your account can't do this.");
    }
    org.slf4j.MDC.put(RequestLogContext.ORG_ID, target.orgId().toString());
    try {
      log.info("organization deletion requested: jobId={}", job.jobId());
    } finally {
      org.slf4j.MDC.remove(RequestLogContext.ORG_ID);
    }
    // At once, not only when the job's DRAIN runs: stop its work and drop its caches.
    reviews.stopOrganization(target.orgId(), settings.drainTimeout()).exceptionally(e -> null);
    try {
      evict(target.orgId());
    } catch (RuntimeException e) {
      log.warn("could not drop the caches of a deleting organization yet: {}", e.getClass().getSimpleName());
    }
    actor.tell(new OffboardingActor.Wake());
    return job;
  }

  public List<OffboardingJob> jobs() {
    return store.jobs();
  }

  public Optional<OffboardingJob> job(UUID jobId) {
    return store.job(jobId);
  }

  /** A FAILED job runs again from its step. */
  public OffboardingJob retry(UUID jobId) {
    if (store.job(jobId).isEmpty()) {
      throw new NotFoundException("There is no such deletion.");
    }
    if (!store.retry(jobId, clock.instant())) {
      throw new ConflictException(NOT_FAILED);
    }
    actor.tell(new OffboardingActor.Wake());
    return store.job(jobId).orElseThrow();
  }

  @Override
  public void destroy() {
    actor.tell(new OffboardingActor.Stop());
  }
}
