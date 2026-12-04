package org.enrollcheck.core.action;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import org.enrollcheck.core.model.Action;

/**
 * v1's only executor (FR-18): writes the approved draft to {@code <outboxDir>/<sessionId>-<actionId>.txt}
 * and sends nothing (SPEC section 12). A file that already exists is never overwritten.
 */
public final class OutboxExecutor implements ActionExecutor {

  private final Path outboxDir;

  public OutboxExecutor(Path outboxDir) {
    this.outboxDir = Objects.requireNonNull(outboxDir, "outboxDir");
  }

  public static Path fileFor(Path outboxDir, String sessionId, String actionId) {
    return outboxDir.resolve(sessionId + "-" + actionId + ".txt");
  }

  @Override
  public String execute(org.enrollcheck.core.store.OrgId orgId, String sessionId, String packetId, Action action)
      throws IOException {
    Files.createDirectories(outboxDir);
    Path file = fileFor(outboxDir, sessionId, action.actionId());
    String text = "Action: " + action.actionId() + " (" + action.actionType() + ")\n"
        + "To: " + action.recipientRole() + "\n"
        + "Packet: " + packetId + "\n"
        + "Session: " + sessionId + "\n"
        + "Findings: " + String.join(", ", action.findingIds()) + "\n"
        + "Approved by: " + action.decidedBy() + "\n"
        + "Note: saved to the outbox only; EnrollCheck v1 never sends.\n"
        + "\n"
        + action.draft() + (action.draft().endsWith("\n") ? "" : "\n");
    Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    return file.toString();
  }
}
