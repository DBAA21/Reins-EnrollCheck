package org.enrollcheck.app.eval;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.packet.ManifestLoader;
import org.enrollcheck.core.util.Json;

/**
 * A labeled test set folder: {@code packets/<id>/} (manifest, documents, expected.json, truth.json)
 * and {@code split.json} ({@code dev} and {@code test} lists, D2).
 */
public record TestSet(Path root, List<Item> items) {

  public record Item(Packet packet, Path dir, String split, String source, List<ExpectedIssue> expected) {}

  public static TestSet load(Path root) throws IOException {
    Map<String, String> split = new HashMap<>();
    Path splitFile = root.resolve("split.json");
    if (Files.exists(splitFile)) {
      JsonNode s = Json.mapper().readTree(splitFile.toFile());
      s.path("dev").forEach(n -> split.put(n.asText(), "dev"));
      s.path("test").forEach(n -> split.put(n.asText(), "test"));
    }
    List<Item> items = new ArrayList<>();
    List<Path> dirs;
    try (var list = Files.list(root.resolve("packets"))) {
      dirs = list.filter(Files::isDirectory).sorted().toList();
    }
    for (Path dir : dirs) {
      Packet packet;
      try {
        packet = new ManifestLoader().load(dir);
      } catch (org.enrollcheck.core.packet.PacketValidationException e) {
        throw new IOException("test packet " + dir + " is invalid: " + e.problems(), e);
      }
      JsonNode e = Json.mapper().readTree(dir.resolve("expected.json").toFile());
      List<ExpectedIssue> issues = new ArrayList<>();
      for (JsonNode i : e.path("issues")) {
        issues.add(new ExpectedIssue(i.get("requirementId").asText(), FindingType.valueOf(i.get("type").asText()),
            i.hasNonNull("documentId") ? i.get("documentId").asText() : null));
      }
      // A packet split.json doesn't list is "unsplit": reported in results.csv, never in the headline.
      items.add(new Item(packet, dir, split.isEmpty() ? "test" : split.getOrDefault(packet.packetId(), "unsplit"),
          e.path("source").asText("?"),
          List.copyOf(issues)));
    }
    return new TestSet(root, List.copyOf(items));
  }
}
