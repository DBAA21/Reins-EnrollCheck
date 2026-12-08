package org.enrollcheck.web;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.enrollcheck.api.ApplicantField;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.actors.ReviewSupervisor;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.packet.PacketAssembler;
import org.enrollcheck.core.packet.PacketValidationException;
import org.enrollcheck.core.util.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Turns an upload into a packet of one organization and starts its review (FR-01, UI-01, UI-02, PI-01). Everything is
 * checked before the review starts: the domain (installed and enabled for the organization), the applicant form
 * against the plugin's applicantFields, each file's type and size, and each document's text. Files go to the
 * FileStore under the organization (DS-07, TI-03). A refused upload leaves nothing behind and makes no LLM call.
 */
@Service
public class PacketService implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(PacketService.class);
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

  private final ReviewService reviews;
  private final PacketRepository store;
  /** PI-01: which plugins each organization enabled; null in tests that don't check it. */
  private final org.enrollcheck.core.store.OrganizationStore orgs;
  private final PacketProgress progress;
  private final WebApprover approver;
  private final WebSettings web;
  private final Clock clock;
  /** DR-17: the organization's zone, for the as-of date. */
  private final OrgTime time;
  /** DR-13: the malware-scan hook, called on every uploaded file. */
  private final UploadScanner scanner;
  /**
   * KL-03..KL-05: the organization's policies and requirement changes, read before a packet is created; null in tests
   * that build the service by hand, where the review service reads the policies itself (and there are no changes).
   */
  private RequirementRepository requirements;
  /** Report reading and packet.json writes happen here, never on an Akka thread (NFR-05). */
  private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "enrollcheck-web-io");
    t.setDaemon(true);
    return t;
  });

  @Autowired
  public PacketService(ReviewService reviews, PacketRepository store, WebSettings web, PacketProgress progress,
      WebApprover approver, org.enrollcheck.core.store.OrganizationStore orgs, UploadScanner scanner, Clock clock,
      OrgTime time, RequirementRepository requirements) {
    this(reviews, store, web, progress, approver, orgs, clock, scanner, time);
    this.requirements = requirements;
  }

  /** Without live progress, a web approver or the enabled-plugin check (tests). */
  PacketService(ReviewService reviews, PacketRepository store, WebSettings web) {
    this(reviews, store, web, new PacketProgress(), new WebApprover(), null, Clock.systemDefaultZone());
  }

  PacketService(ReviewService reviews, PacketRepository store, WebSettings web, PacketProgress progress,
      WebApprover approver, org.enrollcheck.core.store.OrganizationStore orgs, Clock clock) {
    this(reviews, store, web, progress, approver, orgs, clock, UploadScanner.NONE);
  }

  PacketService(ReviewService reviews, PacketRepository store, WebSettings web, PacketProgress progress,
      WebApprover approver, org.enrollcheck.core.store.OrganizationStore orgs, Clock clock, UploadScanner scanner) {
    this(reviews, store, web, progress, approver, orgs, clock, scanner, null);
  }

  /** {@code time}: the organization's zone for the as-of date (DR-17); null in tests without one, which use UTC. */
  PacketService(ReviewService reviews, PacketRepository store, WebSettings web, PacketProgress progress,
      WebApprover approver, org.enrollcheck.core.store.OrganizationStore orgs, Clock clock, UploadScanner scanner,
      OrgTime time) {
    this.time = time;
    this.scanner = scanner;
    this.reviews = reviews;
    this.store = store;
    this.progress = progress;
    this.approver = approver;
    this.orgs = orgs;
    this.web = web;
    this.clock = clock;
    markCutOffReviewsFailed(PacketRepository.RESTARTED);
    if (reviews.handOff()) {
      reconcile();
      // Review finding 8: every stored change of a request updates its packet's status, on the io thread.
      approver.onChange(row -> {
        try {
          io.execute(() -> refreshStatus(row));
        } catch (java.util.concurrent.RejectedExecutionException shuttingDown) {
          // After shutdown the next start's reconcile derives the status from the rows.
        }
      });
    }
  }

  /**
   * FR-25: a review a restart cut off (no report, still Uploaded, Reviewing or Needs approval) is marked Failed, so
   * staff can run it again; nothing is left looking busy. Runs at start, in every organization.
   */
  private void markCutOffReviewsFailed(String why) {
    for (StoredPacket p : store.withStatus(List.of(PacketStatus.UPLOADED, PacketStatus.REVIEWING,
        PacketStatus.NEEDS_APPROVAL))) {
      if (store.report(org(p), p.packetId()).isEmpty()) {
        store.save(p.finished(PacketStatus.FAILED, p.sessionId(), p.trajectoryPath(), why, Map.of()));
        progress.ended(p.packetId(), false);
        // Review finding 1: requests stored before the cut (no report saved) can't be decided any more.
        withdrawAll(org(p), p.packetId(), "the review was cut off before it finished");
      }
    }
  }

  /** FR-25, review finding 1: the packet failed, so none of its requests may still be decided or run. */
  private void withdrawAll(org.enrollcheck.core.store.OrgId orgId, String packetId, String why) {
    for (var row : store.approvals(orgId, packetId)) {
      if (row.state().decidable()) {
        try {
          store.withdraw(row, why);
        } catch (RuntimeException e) {
          log.warn("Could not withdraw a request of packet {}: {}", packetId, e.getClass().getSimpleName());
        }
      }
    }
  }

  /**
   * Startup reconcile in hand-off mode (DR-11, review finding 1), after the FR-25 sweep:
   *
   * <ul>
   *   <li>a finished review whose report shows an action PENDING_APPROVAL that no request holds (a review from
   *       before hand-off) gets a stored request, requested at the report's time, and the ApprovalActor is woken;
   *   <li>a FAILED packet's requests that can still be decided are withdrawn, with an audit event;
   *   <li>each finished review's packet status is derived from its requests again (a change the app missed while
   *       it went down).
   * </ul>
   */
  private void reconcile() {
    for (StoredPacket p : store.withStatus(List.of(PacketStatus.NEEDS_APPROVAL, PacketStatus.DONE))) {
      var orgId = org(p);
      try {
        var report = store.report(orgId, p.packetId());
        if (report.isEmpty() || report.get().status() != SessionStatus.COMPLETED) {
          continue;
        }
        var rows = store.approvals(orgId, p.packetId());
        if (rows.isEmpty()) {
          var plugin = reviews.registry().find(p.pluginId());
          List<org.enrollcheck.core.approval.PendingApproval> missing = new ArrayList<>();
          for (var a : report.get().actions()) {
            if (a.status() == ActionStatus.PENDING_APPROVAL && plugin.isPresent() && report.get().sessionId() != null) {
              missing.add(org.enrollcheck.core.approval.PendingApproval.open(orgId, report.get().sessionId(),
                  p.packetId(), p.pluginId(), a, report.get().finishedAt(), reviews.settings().approvalTiming()));
            }
          }
          if (!missing.isEmpty()) {
            store.storeApprovals(missing);
            reviews.open(orgId, missing.stream().map(org.enrollcheck.core.approval.PendingApproval::actionId).toList());
            rows = store.approvals(orgId, p.packetId());
          }
        }
        PacketStatus status = status(report.get(), rows);
        if (status != p.status()) {
          store.save(p.withStatus(status));
        }
      } catch (RuntimeException e) {
        log.warn("Could not reconcile the requests of packet {}: {}", p.packetId(), e.getClass().getSimpleName());
      }
    }
    for (StoredPacket p : store.withStatus(List.of(PacketStatus.FAILED))) {
      withdrawAll(org(p), p.packetId(), "the packet's review failed");
    }
  }

  /** A request changed: its packet's status follows its requests (review finding 8). Runs on the io thread. */
  private void refreshStatus(org.enrollcheck.core.approval.PendingApproval row) {
    var orgId = row.orgId();
    org.slf4j.MDC.put(RequestLogContext.ORG_ID, orgId.toString());
    try {
      var p = store.find(orgId, row.packetId());
      if (p.isEmpty() || (p.get().status() != PacketStatus.NEEDS_APPROVAL && p.get().status() != PacketStatus.DONE)) {
        return;
      }
      var report = store.report(orgId, row.packetId());
      if (report.isEmpty()) {
        return;  // finish() derives the status once the report is saved
      }
      PacketStatus status = status(report.get(), store.approvals(orgId, row.packetId()));
      if (status != p.get().status()) {
        store.save(p.get().withStatus(status));
      }
    } catch (RuntimeException e) {
      log.warn("Could not update the status of packet {}: {}", row.packetId(), e.getClass().getSimpleName());
    } finally {
      org.slf4j.MDC.remove(RequestLogContext.ORG_ID);
    }
  }

  private static org.enrollcheck.core.store.OrgId org(StoredPacket p) {
    return org.enrollcheck.core.store.OrgId.of(p.orgId());
  }

  /**
   * DR-16: an upload that raced its organization's lock leaves no empty folders behind (the deletion's last sweep
   * removes anything later still). Never hides the original failure.
   */
  private void pruneIfDeleting(org.enrollcheck.core.store.OrgId orgId, String packetId) {
    try {
      if (orgs != null && !orgs.active(orgId)) {
        store.pruneFolders(orgId, packetId);
      }
    } catch (RuntimeException ignored) {
      // the original failure is what the caller needs
    }
  }

  /** DR-16: what a new packet of an organization that is being deleted is told. */
  static final String ORGANIZATION_DELETED = "This organization is being deleted.";

  /** One uploaded file: its name as the browser sent it, and its bytes. */
  public record Upload(String fileName, byte[] bytes) {}

  /**
   * Checks the upload, writes {@code upload/} with manifest.json, and starts the review. Returns the new packet
   * at once (status Reviewing); the review finishes in the background.
   *
   * @param documentTypes the document type of each file, by file name; a file left out is untagged and the
   *     Reviewer classifies it (UI-03)
   */
  public StoredPacket create(org.enrollcheck.core.store.OrgId orgId, String pluginId, Map<String, String> applicant,
      Map<String, String> documentTypes, List<Upload> uploads) {
    return create(orgId, pluginId, applicant, documentTypes, uploads, null);
  }

  /**
   * FR-25, FR-26: reviews a packet again, as a new entry with the same files, form and document types. Each run keeps
   * its own report and audit log; the new one records which packet it repeats. A packet still under review can't be
   * run again yet.
   */
  public StoredPacket rerun(org.enrollcheck.core.store.OrgId orgId, String packetId) {
    StoredPacket old = store.find(orgId, packetId)
        .orElseThrow(() -> new NotFoundException("There is no packet " + packetId + "."));
    if (old.status() == PacketStatus.UPLOADED || old.status() == PacketStatus.REVIEWING
        || old.status() == PacketStatus.NEEDS_APPROVAL) {
      throw new ConflictException("This packet is still being reviewed. Wait until its review has finished.");
    }
    List<Upload> uploads = new ArrayList<>();
    Map<String, String> types = new LinkedHashMap<>();
    try {
      for (var d : old.documents()) {
        byte[] bytes = store.documentBytes(orgId, packetId, d.documentId())
            .orElseThrow(() -> new IOException("no file for " + d.documentId()));
        uploads.add(new Upload(d.fileName(), bytes));
        if (!d.typeId().equals(Document.UNTAGGED)) {
          types.put(d.fileName(), d.typeId());
        }
      }
    } catch (IOException | RuntimeException e) {
      log.warn("Can't read the files of {} for a new review: {}", packetId, e.toString());
      throw new UploadException("The files of this packet can't be read any more. Upload them again.");
    }
    return create(orgId, old.pluginId(), old.applicant(), types, uploads, packetId);
  }

  private StoredPacket create(org.enrollcheck.core.store.OrgId orgId, String pluginId, Map<String, String> applicant,
      Map<String, String> documentTypes, List<Upload> uploads, String rerunOf) {
    if (orgs != null && !orgs.active(orgId)) {
      // DR-16: nothing new for an organization that is being deleted.
      throw new ConflictException(ORGANIZATION_DELETED);
    }
    EnrollCheckPlugin plugin = reviews.registry().find(pluginId == null ? "" : pluginId)
        .orElseThrow(() -> new UploadException("Choose one of the installed checklists."));
    if (orgs != null && !orgs.enabledPlugins(orgId).contains(plugin.id())) {
      // PI-01: only the domains the organization's Org admin turned on.
      throw new UploadException("That checklist isn't turned on for your organization. Ask an Org admin to turn it on in Admin → Checklists.");
    }
    List<String> problems = new ArrayList<>();
    Map<String, String> answers = checkApplicant(plugin, applicant == null ? Map.of() : applicant, problems);
    List<Upload> files = expand(uploads == null ? List.of() : uploads, problems);
    Map<String, String> types = documentTypes == null ? Map.of() : documentTypes;
    var knownTypes = plugin.requirements().documentTypes().stream().map(t -> t.id()).toList();
    var names = files.stream().map(Upload::fileName).toList();
    names.stream().filter(n -> java.util.Collections.frequency(names, n) > 1).distinct()
        .forEach(n -> problems.add("Two files are named " + n + ". Rename one so each can get its own type."));
    types.forEach((file, type) -> {
      if (!knownTypes.contains(type)) {
        problems.add("The document type chosen for " + file + " is not one this checklist uses.");
      } else if (!names.contains(file) && problems.isEmpty()) {
        problems.add("A document type was chosen for " + file + ", but no file of that name was uploaded.");
      }
    });
    if (files.isEmpty() && problems.isEmpty()) {
      problems.add("Add at least one document.");
    }
    if (!problems.isEmpty()) {
      throw new UploadException(problems);
    }

    // DECISIONS "Lines S and R": what the review needs from the organization (its knowledge and requirement changes
    // here, its time zone below) is read before anything is written. A failed read answers 503 and leaves nothing.
    org.enrollcheck.core.store.ReviewSnapshot snapshot = requirements == null ? null
        : requirements.snapshot(orgId, plugin.id());

    // DR-02: a UUID, never a counter.
    String packetId = UUID.randomUUID().toString();
    // DR-17: today in the organization's zone, read before any file or row is written; an unreadable zone fails the
    // request (503, nothing written), never a silent UTC. The zone is logged with the date (NFR-07).
    java.time.ZoneId zone = time == null ? java.time.ZoneOffset.UTC : time.zone(orgId);
    LocalDate asOf = LocalDate.ofInstant(clock.instant(), zone);
    log.info("Packet {} is reviewed as of {} in the time zone {}", packetId, asOf, zone.getId());
    Packet packet;
    List<String> keys = new ArrayList<>();
    List<PacketAssembler.DocumentContent> contents = new ArrayList<>();
    List<StoredPacket.StoredDocument> stored = new ArrayList<>();
    try {
      int n = 1;
      for (Upload f : files) {
        String name = String.format(Locale.ROOT, "%02d-%s", n, safeName(f.fileName()));
        String key = store.putFile(orgId, packetId, name, f.bytes());
        keys.add(key);
        contents.add(new PacketAssembler.DocumentContent("d" + n, types.getOrDefault(f.fileName(), Document.UNTAGGED),
            f.fileName(), f.bytes()));
        n++;
      }
      packet = PacketAssembler.assemble(packetId, pluginId, asOf, answers, contents);
    } catch (PacketValidationException e) {
      store.deleteFiles(orgId, keys);
      throw new UploadException(List.of("The documents could not be read: " + String.join("; ", e.problems())));
    } catch (RuntimeException e) {
      store.deleteFiles(orgId, keys);
      throw e;
    }
    for (int i = 0; i < files.size(); i++) {
      var d = packet.documents().get(i);
      stored.add(new StoredPacket.StoredDocument(d.documentId(), d.declaredType(), files.get(i).fileName(),
          d.pages().size(), keys.get(i)));
    }

    Instant now = clock.instant();
    StoredPacket created = new StoredPacket(packetId, pluginId, answers, asOf, stored, now, PacketStatus.UPLOADED,
        null, null, null, null, Map.of(), rerunOf, orgId.toString())
        .withRequirements(snapshot == null ? org.enrollcheck.core.requirements.OrgRequirements.NONE
            : snapshot.requirements())
        .reviewing(now);
    try {
      store.save(created);
    } catch (RuntimeException e) {
      // No packet points at these files.
      store.deleteFiles(orgId, keys);
      pruneIfDeleting(orgId, packetId);
      throw e;
    }
    progress.start(packetId);
    java.util.function.Consumer<org.enrollcheck.core.model.TrajectoryEvent> onEvent = e -> {
      progress.onEvent(packetId, e);
      // Wait mode only: the packet waits while its session does. In hand-off mode requests show once the report
      // is saved (their audit log is complete then), so the packet stays Reviewing until finish().
      if (!reviews.handOff() && e.eventType() == org.enrollcheck.core.model.EventType.APPROVAL_REQUESTED) {
        String sessionId = e.sessionId();
        io.execute(() -> waitingForApproval(orgId, packetId, sessionId));
      }
    };
    (snapshot == null ? reviews.submit(orgId, packet, onEvent) : reviews.submit(orgId, packet, snapshot, onEvent))
        .whenCompleteAsync((result, failure) -> finish(created, result, failure), io);
    return created;
  }

  /** UI-12: what staff read when a review stops. The technical cause goes to the server log and the audit log. */
  static final String STOPPED = "The review stopped before it finished. Try again.";
  static final String LIMIT = "The review stopped because it reached its limit of steps or cost. Try again, or "
      + "ask the operator to check the review limits.";
  static final String NOT_STARTED = "The review could not start. Try again.";
  static final String SERVER_STOPPED = "The server stopped during the review. Try again.";

  /** SPEC section 2: Reviewing → Needs approval once a document request waits for sign-off. Runs on the io thread. */
  private void waitingForApproval(org.enrollcheck.core.store.OrgId orgId, String packetId, String sessionId) {
    var found = store.find(orgId, packetId).filter(p -> p.status() == PacketStatus.REVIEWING);
    if (found.isEmpty()) {
      return;
    }
    var waiting = found.get().waitingForApproval(sessionId, "audit:" + sessionId, Map.of());
    var events = store.events(orgId, waiting);
    store.saveInterim(orgId, packetId, interimFindings(events));
    store.save(found.get().waitingForApproval(sessionId, "audit:" + sessionId, ruleOutcomes(events)));
  }

  /**
   * The findings as the session holds them once every verdict is in: each finding's last FINDING_PROPOSED, with its
   * final VERDICT applied. Document requests are only built after the last verdict, so this is complete while a
   * request waits.
   */
  static List<org.enrollcheck.core.model.Finding> interimFindings(List<org.enrollcheck.core.model.TrajectoryEvent> events) {
    Map<String, org.enrollcheck.core.model.Finding> byId = new LinkedHashMap<>();
    for (var e : events) {
      try {
        switch (e.eventType()) {
          case FINDING_PROPOSED -> {
            var f = Json.mapper().convertValue(e.payload().get("finding"), org.enrollcheck.core.model.Finding.class);
            byId.put(f.findingId(), f);
          }
          case VERDICT -> {
            var f = byId.get(String.valueOf(e.payload().get("findingId")));
            if (f != null && Boolean.TRUE.equals(e.payload().get("final"))) {
              Object reason = e.payload().get("reason");
              byId.put(f.findingId(), f.withVerdict(
                  org.enrollcheck.core.model.FindingStatus.valueOf(String.valueOf(e.payload().get("status"))),
                  reason == null ? null : String.valueOf(reason)));
            }
          }
          default -> { }
        }
      } catch (IllegalArgumentException ignored) {
        // a payload this view doesn't need
      }
    }
    return List.copyOf(byId.values());
  }

  /** Records the end of a review. Runs on the io thread, never an Akka thread. */
  void finish(StoredPacket stored, ReviewSupervisor.SubmitResult result, Throwable failure) {
    var orgId = org(stored);
    // DR-07: lines logged here, outside any request, still name the organization.
    org.slf4j.MDC.put(RequestLogContext.ORG_ID, orgId.toString());
    try {
      progress.ended(stored.packetId(), failure == null && result instanceof ReviewSupervisor.ReviewDone done
          && done.report().status() == SessionStatus.COMPLETED);
      if (failure != null) {
        log.warn("Review of {} did not finish: {}", stored.packetId(), failure.toString());
        var now = store.find(orgId, stored.packetId()).orElse(stored);
        store.save(now.finished(PacketStatus.FAILED, now.sessionId(), now.trajectoryPath(), STOPPED, Map.of()));
        withdrawAll(orgId, stored.packetId(), "the review did not finish");
      } else if (result instanceof ReviewSupervisor.Rejected rejected) {
        log.warn("Review of {} was rejected: {}", stored.packetId(), rejected.reason());
        store.save(stored.finished(PacketStatus.FAILED, null, null,
            ReviewSupervisor.SHUTTING_DOWN.equals(rejected.reason()) ? SERVER_STOPPED : NOT_STARTED, Map.of()));
      } else if (result instanceof ReviewSupervisor.ReviewDone done) {
        ReviewReport report = done.report();
        store.saveReport(orgId, stored.packetId(), report);
        store.clearInterim(orgId, stored.packetId());  // the report holds the findings now
        String error = null;
        if (report.status() != SessionStatus.COMPLETED) {
          log.warn("Review of {} ended {}: {}", stored.packetId(), report.status(), report.error());
          error = report.status() == SessionStatus.BUDGET_EXCEEDED ? LIMIT : STOPPED;
        }
        // Review finding 8: the status follows the stored requests (an APPROVED one is not done yet).
        var rows = store.approvals(orgId, stored.packetId());
        if (report.status() != SessionStatus.COMPLETED) {
          // Review finding 1: requests stored by a review that then failed are withdrawn.
          withdrawAll(orgId, stored.packetId(), "the review failed");
          rows = store.approvals(orgId, stored.packetId());
        }
        PacketStatus status = status(report, rows);
        // Rules run before the Reviewer and the Judge, so after a failure their PASS proves nothing.
        var finished = stored.finished(status, report.sessionId(), report.trajectoryPath(), null, Map.of());
        var outcomes = report.status() == SessionStatus.COMPLETED ? ruleOutcomes(store.events(orgId, finished))
            : Map.<String, List<String>>of();
        store.save(stored.finished(status, report.sessionId(), report.trajectoryPath(), error, outcomes));
        // A decision that landed between the rows being read and this save is caught by its own change event,
        // which runs after this on the same io thread.
      }
    } catch (RuntimeException e) {
      log.error("Could not record the end of the review of {}", stored.packetId(), e);
    } finally {
      org.slf4j.MDC.remove(RequestLogContext.ORG_ID);
    }
  }

  /** Rule outcomes by requirement, from the RULE_RESULT events. */
  static Map<String, List<String>> ruleOutcomes(List<org.enrollcheck.core.model.TrajectoryEvent> events) {
    Map<String, List<String>> out = new LinkedHashMap<>();
    for (var e : events) {
      if (e.eventType() == org.enrollcheck.core.model.EventType.RULE_RESULT) {
        out.computeIfAbsent(String.valueOf(e.payload().get("requirementId")), k -> new ArrayList<>())
            .add(String.valueOf(e.payload().get("outcome")));
      }
    }
    return out;
  }

  /**
   * SPEC section 2 packet status in hand-off mode: from the stored requests when there are any (OPEN, ESCALATED and
   * APPROVED are not done), otherwise from the report.
   */
  static PacketStatus status(ReviewReport report, List<org.enrollcheck.core.approval.PendingApproval> rows) {
    if (report.status() != SessionStatus.COMPLETED) {
      return PacketStatus.FAILED;
    }
    if (rows.isEmpty()) {
      return status(report);
    }
    return rows.stream().anyMatch(r -> r.state().unfinished()) ? PacketStatus.NEEDS_APPROVAL : PacketStatus.DONE;
  }

  /** SPEC section 2 packet status from the session's report. */
  static PacketStatus status(ReviewReport report) {
    if (report.status() != SessionStatus.COMPLETED) {
      return PacketStatus.FAILED;
    }
    boolean waiting = report.actions().stream().anyMatch(a -> a.status() == ActionStatus.PENDING_APPROVAL);
    return waiting ? PacketStatus.NEEDS_APPROVAL : PacketStatus.DONE;
  }

  /** Known fields only; required ones present; dates ISO; emails plausible; choices from the options. */
  private static Map<String, String> checkApplicant(EnrollCheckPlugin plugin, Map<String, String> given,
      List<String> problems) {
    Map<String, String> out = new LinkedHashMap<>();
    var fields = plugin.requirements().applicantFields();
    for (String key : given.keySet()) {
      if (fields.stream().noneMatch(f -> f.id().equals(key))) {
        problems.add("The form has no field called " + key + ".");
      }
    }
    for (ApplicantField f : fields) {
      String v = given.get(f.id());
      if (v == null || v.isBlank()) {
        if (f.required()) {
          problems.add(f.label() + " is required.");
        }
        continue;
      }
      v = v.strip();
      switch (f.type()) {
        case DATE -> {
          try {
            LocalDate.parse(v);
          } catch (DateTimeParseException e) {
            problems.add(f.label() + " must be a date (YYYY-MM-DD).");
          }
        }
        case EMAIL -> {
          if (!EMAIL.matcher(v).matches()) {
            problems.add(f.label() + " must be an email address.");
          }
        }
        case CHOICE -> {
          if (!f.options().contains(v)) {
            problems.add(f.label() + " must be one of: " + String.join(", ", f.options()) + ".");
          }
        }
        case TEXT -> { }
      }
      out.put(f.id(), v);
    }
    return out;
  }

  /** The most files one zip may hold; more is refused (a zip of thousands of tiny entries is not a packet). */
  static final int MAX_ZIP_ENTRIES = 200;

  /**
   * Allowed types and sizes (UI-02): PDF, TXT and MD files, or one zip of them. One byte budget covers the whole
   * packet, unpacked zip entries included; reading stops as soon as a limit is passed.
   */
  private List<Upload> expand(List<Upload> uploads, List<String> problems) {
    List<Upload> out = new ArrayList<>();
    long[] total = {0};
    long zips = uploads.stream().filter(u -> extension(u.fileName()).equals(".zip")).count();
    if (zips > 1) {
      problems.add("Upload one zip at a time, or the files themselves.");
      return out;
    }
    for (Upload u : uploads) {
      String name = baseName(u.fileName());
      String ext = extension(name);
      if (!web.accept().contains(ext)) {
        problems.add(name + " can't be used: upload PDF, TXT or MD files, or one zip of them.");
        continue;
      }
      if (u.bytes().length > web.maxFileBytes()) {
        problems.add(name + " is too large: the limit is " + megabytes(web.maxFileBytes()) + " per file.");
        continue;
      }
      if (!acceptable(name, ext, u.bytes(), problems)) {
        continue;
      }
      if (ext.equals(".zip")) {
        out.addAll(unzip(name, u.bytes(), total, problems));
      } else {
        total[0] += u.bytes().length;
        out.add(new Upload(name, u.bytes()));
      }
      if (total[0] > web.maxPacketBytes()) {
        problems.add("The packet is too large: the limit is " + megabytes(web.maxPacketBytes()) + " in all.");
        return out;
      }
    }
    return out;
  }

  private List<Upload> unzip(String zipName, byte[] zip, long[] total, List<String> problems) {
    List<Upload> out = new ArrayList<>();
    int entries = 0;
    try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
      ZipEntry e;
      while ((e = in.getNextEntry()) != null) {
        if (++entries > MAX_ZIP_ENTRIES) {
          problems.add(zipName + " holds too many files: the limit is " + MAX_ZIP_ENTRIES + ".");
          return out;
        }
        String name = baseName(e.getName());
        if (e.isDirectory() || name.isEmpty() || name.startsWith(".") || e.getName().startsWith("__MACOSX")) {
          continue;
        }
        String ext = extension(name);
        if (!web.accept().contains(ext) || ext.equals(".zip")) {
          problems.add(name + " in " + zipName + " can't be used: only PDF, TXT and MD files are read.");
          continue;
        }
        byte[] bytes = in.readNBytes((int) Math.min(web.maxFileBytes() + 1, Integer.MAX_VALUE - 8));
        if (bytes.length > web.maxFileBytes()) {
          problems.add(name + " in " + zipName + " is too large: the limit is " + megabytes(web.maxFileBytes())
              + " per file.");
          return out;
        }
        total[0] += bytes.length;
        if (total[0] > web.maxPacketBytes()) {
          return out; // expand() reports the packet limit
        }
        if (!acceptable(name + " in " + zipName, ext, bytes, problems)) {
          continue;
        }
        out.add(new Upload(name, bytes));
      }
    } catch (IOException | IllegalArgumentException e) {
      problems.add(zipName + " is not a readable zip file.");
    }
    return out;
  }

  /** DR-13: the content matches the name, and the scan hook lets it through. */
  private boolean acceptable(String label, String ext, byte[] bytes, List<String> problems) {
    var wrong = UploadInspector.problem(label, ext, bytes);
    if (wrong.isPresent()) {
      problems.add(wrong.get());
      return false;
    }
    var refused = scanner.scan(label, bytes);
    refused.ifPresent(problems::add);
    return refused.isEmpty();
  }

  private static String extension(String fileName) {
    String n = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
    int dot = n.lastIndexOf('.');
    return dot < 0 ? "" : n.substring(dot);
  }

  /** The last part of a name as a browser or zip gave it, without folders or control characters. */
  static String baseName(String fileName) {
    if (fileName == null) {
      return "";
    }
    String n = fileName.replace('\\', '/');
    n = n.substring(n.lastIndexOf('/') + 1);
    return n.replaceAll("\\p{Cntrl}", "").strip();
  }

  /** Letters, digits, dot, dash and underscore only, so a stored name can't leave the packet folder. */
  private static String safeName(String fileName) {
    String safe = baseName(fileName).replaceAll("[^A-Za-z0-9._-]", "_");
    if (safe.isEmpty()) {
      return "document";
    }
    return safe.startsWith(".") ? "_" + safe : safe;
  }

  /** A limit in words: "10 MB", or "2 KB" below a megabyte. */
  static String megabytes(long bytes) {
    long mb = 1024 * 1024;
    return bytes >= mb ? (bytes / mb) + " MB" : Math.max(1, bytes / 1024) + " KB";
  }

  /**
   * Spring closes this before the review system, so reviews still running can't report back. They are marked
   * Failed now, never left Reviewing (FR-23); staff can review them again.
   */
  @Override
  public void destroy() throws InterruptedException {
    // DR-06: no new review starts while the server goes down.
    reviews.stopAccepting();
    io.shutdown();
    // Completions already queued are recorded first, so a finished review is never overwritten below.
    io.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS);
    markCutOffReviewsFailed(SERVER_STOPPED);
  }
}
