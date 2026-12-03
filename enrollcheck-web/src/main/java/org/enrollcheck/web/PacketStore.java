package org.enrollcheck.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.report.ReportWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.enrollcheck.core.util.Json;
import org.springframework.stereotype.Component;

/**
 * Packets on disk under {@code <dataDir>/packets/<packetId>/}, with an in-memory index. Each change rewrites
 * packet.json through a temp file and an atomic move, so a crash never leaves half a file.
 *
 * <p>FR-25: on start every packet is read back with its report. A review the restart cut off (no report, still
 * Uploaded, Reviewing or Needs approval) is marked Failed, so staff can run it again; nothing is left looking busy.
 */
@Component
public class PacketStore {

  private final Path root;
  private final Map<String, StoredPacket> packets = new ConcurrentHashMap<>();
  private final Map<String, ReviewReport> reports = new ConcurrentHashMap<>();
  private final Map<String, List<Annotation>> annotations = new ConcurrentHashMap<>();
  /** While a document request waits: the findings so far, rebuilt from the audit log (see PacketService). */
  private final Map<String, List<org.enrollcheck.core.model.Finding>> interim = new ConcurrentHashMap<>();

  /** What staff read on a packet whose review a server restart cut off (FR-25, UI-12). */
  public static final String RESTARTED = "The server restarted during the review. Try again.";

  private static final Logger log = LoggerFactory.getLogger(PacketStore.class);

  private final Path sessions;

  public PacketStore(WebSettings web) {
    this.root = web.dataDir().resolve("packets").toAbsolutePath();
    this.sessions = web.dataDir().resolve("sessions").toAbsolutePath();
    load();
  }

  private void load() {
    if (!Files.isDirectory(root)) {
      return;
    }
    try (var dirs = Files.list(root)) {
      for (Path dir : dirs.filter(Files::isDirectory).toList()) {
        Path file = dir.resolve("packet.json");
        if (!Files.exists(file)) {
          continue;
        }
        try {
          StoredPacket p = Json.mapper().readValue(file.toFile(), StoredPacket.class);
          ReviewReport report = null;
          if (p.sessionId() != null) {
            Path r = ReportWriter.reportPath(sessions, p.sessionId());
            if (Files.exists(r)) {
              report = Json.mapper().readValue(r.toFile(), ReviewReport.class);
            }
          }
          boolean cutOff = report == null && (p.status() == PacketStatus.UPLOADED
              || p.status() == PacketStatus.REVIEWING || p.status() == PacketStatus.NEEDS_APPROVAL);
          if (report != null) {
            reports.put(p.packetId(), report);
          }
          Path marks = dir.resolve("annotations.json");
          if (Files.exists(marks)) {
            annotations.put(p.packetId(), List.of(Json.mapper().readValue(marks.toFile(), Annotation[].class)));
          }
          if (cutOff) {
            save(p.finished(PacketStatus.FAILED, p.sessionId(), p.trajectoryPath(), RESTARTED, Map.of()));
          } else {
            packets.put(p.packetId(), p);
          }
        } catch (IOException | RuntimeException e) {
          log.warn("Skipping packet folder {}: {}", dir, e.toString());
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Can't read the packets in " + root, e);
    }
  }

  /** The folder for a packet's files; {@code upload/} holds manifest.json and the documents. */
  public Path folder(String packetId) {
    return root.resolve(packetId);
  }

  public Path uploadFolder(String packetId) {
    return folder(packetId).resolve("upload");
  }

  /**
   * The uploaded file behind one of a packet's documents, looked up in its manifest.json (the id never becomes part
   * of a path, so it can't point outside the packet). Empty when the packet or the document isn't there.
   */
  public Optional<Path> documentFile(String packetId, String documentId) {
    Path upload = uploadFolder(packetId);
    Path manifest = upload.resolve(org.enrollcheck.core.packet.ManifestLoader.MANIFEST);
    if (find(packetId).isEmpty() || !Files.exists(manifest)) {
      return Optional.empty();
    }
    try {
      for (var d : Json.mapper().readTree(manifest.toFile()).path("documents")) {
        if (d.path("documentId").asText().equals(documentId)) {
          Path file = upload.resolve(d.path("file").asText()).normalize();
          return file.startsWith(upload) && Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Can't read the manifest of packet " + packetId, e);
    }
    return Optional.empty();
  }

  private final Map<String, org.enrollcheck.api.model.Packet> loaded = new ConcurrentHashMap<>();

  /**
   * The packet's documents with their page text, read as the review read them (the uploaded files don't change, so
   * this is read once).
   */
  public Optional<org.enrollcheck.api.model.Packet> documents(String packetId) {
    if (find(packetId).isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(loaded.computeIfAbsent(packetId, k -> {
      try {
        return new org.enrollcheck.core.packet.ManifestLoader().load(uploadFolder(k));
      } catch (org.enrollcheck.core.packet.PacketValidationException e) {
        throw new UncheckedIOException(new IOException("Can't read the documents of packet " + k + ": "
            + String.join("; ", e.problems())));
      }
    }));
  }

  public synchronized void save(StoredPacket packet) {
    try {
      Path dir = folder(packet.packetId());
      Files.createDirectories(dir);
      Path tmp = Files.createTempFile(dir, "packet", ".json.tmp");
      Json.mapper().writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), packet);
      Files.move(tmp, dir.resolve("packet.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      throw new UncheckedIOException("Can't save packet " + packet.packetId(), e);
    }
    packets.put(packet.packetId(), packet);
  }

  public void saveReport(String packetId, ReviewReport report) {
    reports.put(packetId, report);
  }

  public void saveInterim(String packetId, List<org.enrollcheck.core.model.Finding> findings) {
    interim.put(packetId, List.copyOf(findings));
  }

  public List<org.enrollcheck.core.model.Finding> interim(String packetId) {
    return interim.getOrDefault(packetId, List.of());
  }

  /** When and why each action of a finished review was decided, from its audit log (read once, then kept). */
  public record Decided(Instant at, String reason) {}

  private final Map<String, Map<String, Decided>> decisions = new ConcurrentHashMap<>();

  public Map<String, Decided> decisions(String packetId) {
    var s = find(packetId);
    if (report(packetId).isEmpty() || s.isEmpty() || s.get().trajectoryPath() == null) {
      return Map.of();
    }
    return decisions.computeIfAbsent(packetId, k -> readDecisions(Path.of(s.get().trajectoryPath())));
  }

  private static Map<String, Decided> readDecisions(Path trajectory) {
    Map<String, Decided> out = new java.util.LinkedHashMap<>();
    try (var lines = Files.lines(trajectory)) {
      lines.forEach(line -> {
        try {
          var e = Json.mapper().readTree(line);
          String type = e.path("eventType").asText();
          if (type.equals("APPROVAL_DECIDED") || type.equals("ESCALATED")) {
            var p = e.path("payload");
            out.put(p.path("actionId").asText(), new Decided(Instant.parse(e.path("timestamp").asText()),
                p.hasNonNull("reason") ? p.path("reason").asText() : null));
          }
        } catch (IOException | RuntimeException ignored) {
          // a cut-off line
        }
      });
    } catch (IOException | UncheckedIOException e) {
      log.warn("Can't read the decisions in {}: {}", trajectory, e.toString());
    }
    return out;
  }

  private final Map<String, SensitiveValues> sensitive = new ConcurrentHashMap<>();

  /** FR-29: the packet's sensitive values; cached once its review has a report (its audit log is then final). */
  public SensitiveValues sensitive(String packetId, org.enrollcheck.api.EnrollCheckPlugin plugin) {
    var s = find(packetId);
    if (s.isEmpty()) {
      return SensitiveValues.NONE;
    }
    if (report(packetId).isEmpty()) {
      return SensitiveValues.of(s.get(), plugin);
    }
    return sensitive.computeIfAbsent(packetId, k -> SensitiveValues.of(s.get(), plugin));
  }

  public List<Annotation> annotations(String packetId) {
    return annotations.getOrDefault(packetId, List.of());
  }

  /** Adds a mark and rewrites annotations.json (atomically, like packet.json). */
  public synchronized void annotate(String packetId, Annotation mark) {
    List<Annotation> next = new java.util.ArrayList<>(annotations(packetId));
    next.add(mark);
    try {
      Path dir = folder(packetId);
      Path tmp = Files.createTempFile(dir, "annotations", ".json.tmp");
      Json.mapper().writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), next);
      Files.move(tmp, dir.resolve("annotations.json"), StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      throw new UncheckedIOException("Can't save the marks of packet " + packetId, e);
    }
    annotations.put(packetId, List.copyOf(next));
  }

  public Optional<StoredPacket> find(String packetId) {
    return Optional.ofNullable(packets.get(packetId));
  }

  public Optional<ReviewReport> report(String packetId) {
    return Optional.ofNullable(reports.get(packetId));
  }

  /** Newest first. */
  public List<StoredPacket> all() {
    return packets.values().stream().sorted(Comparator.comparing(StoredPacket::createdAt).reversed()).toList();
  }
}
