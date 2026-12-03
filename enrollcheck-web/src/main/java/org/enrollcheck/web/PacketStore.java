package org.enrollcheck.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.util.Json;
import org.springframework.stereotype.Component;

/**
 * Packets on disk under {@code <dataDir>/packets/<packetId>/}, with an in-memory index. Each change rewrites
 * packet.json through a temp file and an atomic move, so a crash never leaves half a file. Reading packets back
 * after a restart is the reopened M3 (FR-25).
 */
@Component
public class PacketStore {

  private final Path root;
  private final Map<String, StoredPacket> packets = new ConcurrentHashMap<>();
  private final Map<String, ReviewReport> reports = new ConcurrentHashMap<>();
  /** While a document request waits: the findings so far, rebuilt from the audit log (see PacketService). */
  private final Map<String, List<org.enrollcheck.core.model.Finding>> interim = new ConcurrentHashMap<>();

  public PacketStore(WebSettings web) {
    this.root = web.dataDir().resolve("packets").toAbsolutePath();
  }

  /** The folder for a packet's files; {@code upload/} holds manifest.json and the documents. */
  public Path folder(String packetId) {
    return root.resolve(packetId);
  }

  public Path uploadFolder(String packetId) {
    return folder(packetId).resolve("upload");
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
