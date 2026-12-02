package org.enrollcheck.app.eval;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.enrollcheck.core.util.Json;

/**
 * Real-API spend across eval runs (git-ignored {@code eval/spend.json}). A run with the real client
 * refuses to start once the project total reaches its cap.
 */
public final class SpendLedger {

  private final Path file;
  private final ObjectNode root;

  private SpendLedger(Path file, ObjectNode root) {
    this.file = file;
    this.root = root;
  }

  public static SpendLedger load(Path file) throws IOException {
    ObjectNode root = Files.exists(file) ? (ObjectNode) Json.mapper().readTree(file.toFile())
        : Json.mapper().createObjectNode().put("totalUsd", 0.0);
    if (!root.has("runs")) {
      root.putArray("runs");
    }
    return new SpendLedger(file, root);
  }

  public double totalUsd() {
    return root.path("totalUsd").asDouble();
  }

  public void record(String runId, double costUsd, String when) throws IOException {
    root.put("totalUsd", totalUsd() + costUsd);
    ((ArrayNode) root.get("runs")).addObject().put("runId", runId).put("costUsd", costUsd).put("at", when);
    Files.createDirectories(file.toAbsolutePath().getParent());
    Files.writeString(file, Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n");
  }
}
