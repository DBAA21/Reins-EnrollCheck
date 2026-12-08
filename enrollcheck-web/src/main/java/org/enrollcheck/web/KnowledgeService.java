package org.enrollcheck.web;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Props;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.core.actors.PolicyIndexer;
import org.enrollcheck.core.files.FileStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyJobs;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Organization knowledge uploads and removals (KL-01, KL-02, DR-12). An upload is checked, stored and queued, and the
 * call returns at once; the policy indexer, an actor in the review system started here, indexes it in the background.
 * At shutdown the indexer stops before the review system (Spring destroys this bean first); a document it was working
 * on is claimed again after a restart.
 */
@Component
public class KnowledgeService implements DisposableBean {

  /** Review finding 9: organization knowledge is text the review reads; no zip, whatever packets accept. */
  static final Set<String> ACCEPT = Set.of(".pdf", ".txt", ".md");

  private final KnowledgeRepository repository;
  private final ReviewService reviews;
  private final OrganizationStore orgs;
  private final UploadScanner scanner;
  private final WebSettings web;
  private final Clock clock;
  private final ActorRef<PolicyIndexer.Command> indexer;
  /** KL-04: which citing requirement changes no longer apply; null in tests without requirement changes. */
  private final RequirementRepository requirements;

  @Autowired
  public KnowledgeService(KnowledgeRepository repository, ReviewService reviews, OrganizationStore orgs,
      UploadScanner scanner, WebSettings web, Clock clock, PolicyJobs jobs, KnowledgeBackend backend,
      FileStore files, RequirementRepository requirements) {
    this.requirements = requirements;
    this.repository = repository;
    this.reviews = reviews;
    this.orgs = orgs;
    this.scanner = scanner;
    this.web = web;
    this.clock = clock;
    this.indexer = reviews.actorSystem().systemActorOf(
        // DR-16: no chunks are written for an organization that is being deleted.
        PolicyIndexer.create(jobs, backend.policies(), files, reviews.knowledgeSettings(), clock,
            java.time.Duration.ofSeconds(1), orgs::active),
        "policy-indexer", Props.empty());
  }

  /** One uploaded file: its name as the browser sent it, and its bytes. */
  public record Upload(String fileName, byte[] bytes) {}

  /**
   * Checks every file first and stores nothing unless all pass (all or nothing); then stores them, queues them and
   * wakes the indexer. Returns the new QUEUED documents.
   */
  public List<PolicyDocument> upload(OrgId orgId, String uploadedBy, String pluginId, List<Upload> uploads) {
    if (pluginId == null || reviews.registry().find(pluginId).isEmpty()) {
      throw new UploadException("Choose one of the installed checklists.");
    }
    if (!orgs.enabledPlugins(orgId).contains(pluginId)) {
      throw new UploadException("That checklist isn't turned on for your organization. Ask an Org admin to turn it "
          + "on in Admin → Checklists.");
    }
    List<String> problems = new ArrayList<>();
    List<Upload> files = uploads == null ? List.of() : uploads;
    for (Upload u : files) {
      String name = PacketService.baseName(u.fileName());
      String ext = extension(name);
      if (!ACCEPT.contains(ext)) {
        problems.add(name + " can't be used: policy documents must be PDF, TXT or MD files.");
        continue;
      }
      if (u.bytes().length == 0) {
        problems.add(name + " is empty.");
        continue;
      }
      if (u.bytes().length > web.maxFileBytes()) {
        problems.add(name + " is too large: the limit is " + PacketService.megabytes(web.maxFileBytes())
            + " per file.");
        continue;
      }
      var wrong = UploadInspector.problem(name, ext, u.bytes());
      if (wrong.isPresent()) {
        problems.add(wrong.get());
        continue;
      }
      scanner.scan(name, u.bytes()).ifPresent(problems::add);
    }
    if (files.isEmpty()) {
      problems.add("Add at least one document.");
    }
    if (!problems.isEmpty()) {
      throw new UploadException(problems);
    }
    List<PolicyDocument> added = new ArrayList<>();
    try {
      for (Upload u : files) {
        String name = PacketService.baseName(u.fileName());
        UUID id = UUID.randomUUID();
        // The key is ours, never the browser's name (FileStore keys allow only safe characters).
        String key = "knowledge/" + id + "/document" + extension(name);
        var d = PolicyDocument.queued(id, orgId, pluginId, name, key, u.bytes().length, clock.instant(), uploadedBy);
        repository.add(d, u.bytes());
        added.add(d);
      }
    } catch (RuntimeException e) {
      // All or nothing: what was already stored is removed again (the indexer deletes its file).
      added.forEach(d -> repository.requestRemoval(orgId, d.id().toString()));
      indexer.tell(new PolicyIndexer.Wake());
      throw e;
    }
    indexer.tell(new PolicyIndexer.Wake());
    return added;
  }

  /**
   * KL-02: false when the organization has no such listed document. Owner decision 15: a document an active
   * requirement change cites is not removed (409); removing it would silently loosen the organization's requirements.
   */
  public boolean remove(OrgId orgId, String documentId) {
    var result = repository.requestRemoval(orgId, documentId,
        requirements == null ? o -> false : requirements::superseded);
    if (result instanceof org.enrollcheck.core.store.PolicyStore.Removal.Cited cited) {
      throw new ConflictException(citedMessage(cited.citing()));
    }
    boolean removed = result instanceof org.enrollcheck.core.store.PolicyStore.Removal.Removed;
    if (removed) {
      indexer.tell(new PolicyIndexer.Wake());
    }
    return removed;
  }

  /** "This policy is cited by your requirement change ORG-1 on Library card. Undo ... in Admin → Requirements first." */
  String citedMessage(List<org.enrollcheck.core.store.RequirementOverride> citing) {
    List<String> names = citing.stream().map(o -> o.requirementId() + " on " + reviews.registry().find(o.pluginId())
        .map(p -> p.requirements().displayName()).orElse(o.pluginId())).distinct().toList();
    String which = names.size() == 1 ? "your requirement change " + names.get(0)
        : "your requirement changes " + String.join(", ", names.subList(0, names.size() - 1)) + " and "
            + names.get(names.size() - 1);
    return "This policy is cited by " + which + ". Undo or remove " + (names.size() == 1 ? "that change" : "them")
        + " in Admin → Requirements first.";
  }

  private static String extension(String fileName) {
    int dot = fileName.lastIndexOf('.');
    return dot < 0 ? "" : fileName.substring(dot).toLowerCase(Locale.ROOT);
  }

  @Override
  public void destroy() {
    indexer.tell(new PolicyIndexer.Stop());
  }
}
