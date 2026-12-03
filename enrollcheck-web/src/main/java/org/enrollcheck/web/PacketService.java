package org.enrollcheck.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.enrollcheck.core.packet.ManifestLoader;
import org.enrollcheck.core.packet.PacketValidationException;
import org.enrollcheck.core.util.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Turns an upload into a packet folder and starts its review (FR-01, UI-01, UI-02). Everything is checked
 * before the review starts: the domain, the applicant form against the plugin's applicantFields, each file's
 * type and size, and finally the manifest the app wrote, through the core's ManifestLoader. A refused upload
 * leaves nothing behind and makes no LLM call.
 */
@Service
public class PacketService implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(PacketService.class);
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

  private final ReviewService reviews;
  private final PacketStore store;
  private final PacketProgress progress;
  private final WebApprover approver;
  private final WebSettings web;
  private final Clock clock;
  /** Report reading and packet.json writes happen here, never on an Akka thread (NFR-05). */
  private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "enrollcheck-web-io");
    t.setDaemon(true);
    return t;
  });

  @Autowired
  public PacketService(ReviewService reviews, PacketStore store, WebSettings web, PacketProgress progress,
      WebApprover approver) {
    this(reviews, store, web, progress, approver, Clock.systemDefaultZone());
  }

  /** Without live progress or a web approver (tests). */
  PacketService(ReviewService reviews, PacketStore store, WebSettings web) {
    this(reviews, store, web, new PacketProgress(), new WebApprover(), Clock.systemDefaultZone());
  }

  PacketService(ReviewService reviews, PacketStore store, WebSettings web, PacketProgress progress,
      WebApprover approver, Clock clock) {
    this.reviews = reviews;
    this.store = store;
    this.progress = progress;
    this.approver = approver;
    this.web = web;
    this.clock = clock;
  }

  /** One uploaded file: its name as the browser sent it, and its bytes. */
  public record Upload(String fileName, byte[] bytes) {}

  /**
   * Checks the upload, writes {@code upload/} with manifest.json, and starts the review. Returns the new packet
   * at once (status Reviewing); the review finishes in the background.
   *
   * @param documentTypes the document type of each file, by file name; a file left out is untagged and the
   *     Reviewer classifies it (UI-03)
   */
  public StoredPacket create(String pluginId, Map<String, String> applicant, Map<String, String> documentTypes,
      List<Upload> uploads) {
    return create(pluginId, applicant, documentTypes, uploads, null);
  }

  /**
   * FR-25, FR-26: reviews a packet again, as a new entry with the same files, form and document types. Each run keeps
   * its own report and audit log; the new one records which packet it repeats. A packet still under review can't be
   * run again yet.
   */
  public StoredPacket rerun(String packetId) {
    StoredPacket old = store.find(packetId)
        .orElseThrow(() -> new NotFoundException("There is no packet " + packetId + "."));
    if (old.status() == PacketStatus.UPLOADED || old.status() == PacketStatus.REVIEWING
        || old.status() == PacketStatus.NEEDS_APPROVAL) {
      throw new ConflictException("This packet is still being reviewed. Wait until its review has finished.");
    }
    List<Upload> uploads = new ArrayList<>();
    Map<String, String> types = new LinkedHashMap<>();
    try {
      var manifest = Json.mapper().readTree(store.uploadFolder(packetId).resolve(ManifestLoader.MANIFEST).toFile());
      var docs = manifest.path("documents");
      for (int i = 0; i < old.documents().size(); i++) {
        var d = old.documents().get(i);
        byte[] bytes = Files.readAllBytes(store.uploadFolder(packetId).resolve(docs.get(i).path("file").asText()));
        uploads.add(new Upload(d.fileName(), bytes));
        if (!d.typeId().equals(Document.UNTAGGED)) {
          types.put(d.fileName(), d.typeId());
        }
      }
    } catch (IOException | RuntimeException e) {
      log.warn("Can't read the files of {} for a new review: {}", packetId, e.toString());
      throw new UploadException("The files of this packet can't be read any more. Upload them again.");
    }
    return create(old.pluginId(), old.applicant(), types, uploads, packetId);
  }

  private StoredPacket create(String pluginId, Map<String, String> applicant, Map<String, String> documentTypes,
      List<Upload> uploads, String rerunOf) {
    EnrollCheckPlugin plugin = reviews.registry().find(pluginId == null ? "" : pluginId)
        .orElseThrow(() -> new UploadException("Choose one of the installed domains."));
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
        problems.add("The document type chosen for " + file + " is not one this domain uses.");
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

    String packetId = "p-" + UUID.randomUUID().toString().substring(0, 8);
    LocalDate asOf = LocalDate.now(clock);
    Path dir = store.uploadFolder(packetId);
    Packet packet;
    try {
      Files.createDirectories(dir);
      List<Map<String, Object>> docs = new ArrayList<>();
      int n = 1;
      for (Upload f : files) {
        String name = String.format(Locale.ROOT, "%02d-%s", n, safeName(f.fileName()));
        Files.write(dir.resolve(name), f.bytes());
        docs.add(Map.of("documentId", "d" + n, "type", types.getOrDefault(f.fileName(), Document.UNTAGGED), "file", name));
        n++;
      }
      Map<String, Object> manifest = new LinkedHashMap<>();
      manifest.put("packetId", packetId);
      manifest.put("pluginId", pluginId);
      manifest.put("asOfDate", asOf.toString());
      manifest.put("applicant", answers);
      manifest.put("documents", docs);
      Json.mapper().writerWithDefaultPrettyPrinter().writeValue(dir.resolve(ManifestLoader.MANIFEST).toFile(), manifest);
      packet = new ManifestLoader().load(dir);
    } catch (PacketValidationException e) {
      deleteQuietly(store.folder(packetId));
      throw new UploadException(List.of("The documents could not be read: " + String.join("; ", e.problems())));
    } catch (IOException e) {
      deleteQuietly(store.folder(packetId));
      throw new UncheckedIOException(e);
    }

    Instant now = clock.instant();
    List<StoredPacket.StoredDocument> stored = new ArrayList<>();
    for (int i = 0; i < files.size(); i++) {
      var d = packet.documents().get(i);
      stored.add(new StoredPacket.StoredDocument(d.documentId(), d.declaredType(), files.get(i).fileName(),
          d.pages().size()));
    }
    StoredPacket created = new StoredPacket(packetId, pluginId, answers, asOf, stored, now, PacketStatus.UPLOADED,
        null, null, null, null, Map.of(), rerunOf).reviewing(now);
    store.save(created);
    progress.start(packetId);
    reviews.submit(packet, e -> {
          progress.onEvent(packetId, e);
          if (e.eventType() == org.enrollcheck.core.model.EventType.APPROVAL_REQUESTED) {
            String sessionId = e.sessionId();
            io.execute(() -> waitingForApproval(packetId, sessionId));
          }
        })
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
  private void waitingForApproval(String packetId, String sessionId) {
    var found = store.find(packetId).filter(p -> p.status() == PacketStatus.REVIEWING);
    if (found.isEmpty()) {
      return;
    }
    String trajectory = org.enrollcheck.core.report.ReportWriter
        .trajectoryPath(reviews.settings().outputDir(), sessionId).toString();
    store.saveInterim(packetId, interimFindings(trajectory));
    store.save(found.get().waitingForApproval(sessionId, trajectory, ruleOutcomes(trajectory)));
  }

  /**
   * The findings as the session holds them once every verdict is in: each finding's last FINDING_PROPOSED, with its
   * final VERDICT applied. Document requests are only built after the last verdict, so this is complete while a
   * request waits.
   */
  static List<org.enrollcheck.core.model.Finding> interimFindings(String trajectoryPath) {
    Map<String, org.enrollcheck.core.model.Finding> byId = new LinkedHashMap<>();
    try (var lines = Files.lines(Path.of(trajectoryPath))) {
      lines.forEach(line -> {
        try {
          var e = Json.mapper().readTree(line);
          var p = e.path("payload");
          switch (e.path("eventType").asText()) {
            case "FINDING_PROPOSED" -> {
              var f = Json.mapper().treeToValue(p.path("finding"), org.enrollcheck.core.model.Finding.class);
              byId.put(f.findingId(), f);
            }
            case "VERDICT" -> {
              var f = byId.get(p.path("findingId").asText());
              if (f != null && p.path("final").asBoolean(false)) {
                byId.put(f.findingId(), f.withVerdict(
                    org.enrollcheck.core.model.FindingStatus.valueOf(p.path("status").asText()),
                    p.path("reason").asText(null)));
              }
            }
            default -> { }
          }
        } catch (IOException | IllegalArgumentException ignored) {
          // a line cut off, or a payload this view doesn't need
        }
      });
    } catch (IOException | UncheckedIOException e) {
      log.warn("Can't read the audit log {}: {}", trajectoryPath, e.toString());
    }
    return List.copyOf(byId.values());
  }

  /** Records the end of a review. Runs on the io thread, never an Akka thread. */
  void finish(StoredPacket stored, ReviewSupervisor.SubmitResult result, Throwable failure) {
    approver.forget(stored.packetId());
    try {
      progress.ended(stored.packetId(), failure == null && result instanceof ReviewSupervisor.ReviewDone done
          && done.report().status() == SessionStatus.COMPLETED);
      if (failure != null) {
        log.warn("Review of {} did not finish: {}", stored.packetId(), failure.toString());
        var now = store.find(stored.packetId()).orElse(stored);
        store.save(now.finished(PacketStatus.FAILED, now.sessionId(), now.trajectoryPath(), STOPPED, Map.of()));
      } else if (result instanceof ReviewSupervisor.Rejected rejected) {
        log.warn("Review of {} was rejected: {}", stored.packetId(), rejected.reason());
        store.save(stored.finished(PacketStatus.FAILED, null, null, NOT_STARTED, Map.of()));
      } else if (result instanceof ReviewSupervisor.ReviewDone done) {
        ReviewReport report = done.report();
        store.saveReport(stored.packetId(), report);
        String error = null;
        if (report.status() != SessionStatus.COMPLETED) {
          log.warn("Review of {} ended {}: {}", stored.packetId(), report.status(), report.error());
          error = report.status() == SessionStatus.BUDGET_EXCEEDED ? LIMIT : STOPPED;
        }
        // Rules run before the Reviewer and the Judge, so after a failure their PASS proves nothing.
        var outcomes = report.status() == SessionStatus.COMPLETED ? ruleOutcomes(report.trajectoryPath()) : Map.<String, List<String>>of();
        store.save(stored.finished(status(report), report.sessionId(), report.trajectoryPath(), error, outcomes));
      }
    } catch (RuntimeException e) {
      log.error("Could not record the end of the review of {}", stored.packetId(), e);
    }
  }

  /** Rule outcomes by requirement, from the RULE_RESULT events; unreadable lines are skipped. */
  static Map<String, List<String>> ruleOutcomes(String trajectoryPath) {
    Map<String, List<String>> out = new LinkedHashMap<>();
    if (trajectoryPath == null || !Files.exists(Path.of(trajectoryPath))) {
      return out;
    }
    try (var lines = Files.lines(Path.of(trajectoryPath))) {
      lines.forEach(line -> {
        try {
          var e = Json.mapper().readTree(line);
          if ("RULE_RESULT".equals(e.path("eventType").asText())) {
            var p = e.path("payload");
            out.computeIfAbsent(p.path("requirementId").asText(), k -> new ArrayList<>()).add(p.path("outcome").asText());
          }
        } catch (IOException ignored) {
          // a cut-off last line
        }
      });
    } catch (IOException | UncheckedIOException e) {
      log.warn("Can't read the audit log {}: {}", trajectoryPath, e.toString());
    }
    return out;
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
        out.add(new Upload(name, bytes));
      }
    } catch (IOException | IllegalArgumentException e) {
      problems.add(zipName + " is not a readable zip file.");
    }
    return out;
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

  private static void deleteQuietly(Path dir) {
    if (!Files.exists(dir)) {
      return;
    }
    try (var paths = Files.walk(dir)) {
      paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
    } catch (IOException ignored) {
      // the folder is left for the operator; it holds no review
    }
  }

  /**
   * Spring closes this before the review system, so reviews still running can't report back. They are marked
   * Failed now, never left Reviewing (FR-23); staff can review them again.
   */
  @Override
  public void destroy() throws InterruptedException {
    io.shutdown();
    // Completions already queued are recorded first, so a finished review is never overwritten below.
    io.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS);
    for (StoredPacket p : store.all()) {
      if (p.status() == PacketStatus.REVIEWING || p.status() == PacketStatus.NEEDS_APPROVAL && store.report(p.packetId()).isEmpty()) {
        store.save(p.finished(PacketStatus.FAILED, p.sessionId(), p.trajectoryPath(), SERVER_STOPPED, Map.of()));
        progress.ended(p.packetId(), false);
      }
    }
  }
}
