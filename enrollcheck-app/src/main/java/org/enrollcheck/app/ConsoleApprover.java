package org.enrollcheck.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;

/**
 * Asks the person at the terminal to approve or reject each action. Console I/O runs on its own
 * thread, never on an actor dispatcher. End of input is an error, which never approves.
 */
public final class ConsoleApprover implements Approver, AutoCloseable {

  private final BufferedReader in;
  private final PrintStream out;
  private final String person;
  private final ExecutorService console = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "console-approver");
    t.setDaemon(true);
    return t;
  });

  public ConsoleApprover(BufferedReader in, PrintStream out, String person) {
    this.in = in;
    this.out = out;
    this.person = person;
  }

  @Override
  public CompletionStage<Decision> decide(String packetId, Action action) {
    return CompletableFuture.supplyAsync(() -> ask(packetId, action), console);
  }

  private Decision ask(String packetId, Action action) {
    out.println();
    out.println("== Approval needed: " + action.actionType() + " to " + action.recipientRole()
        + " (packet " + packetId + ", action " + action.actionId() + ")");
    out.println("-- draft --");
    out.println(action.draft());
    out.println("-- end of draft --");
    try {
      while (true) {
        out.print("Type 'approve' or 'reject': ");
        out.flush();
        String line = in.readLine();
        if (line == null) {
          throw new IllegalStateException("input ended before a decision was made");
        }
        switch (line.trim().toLowerCase(Locale.ROOT)) {
          case "approve" -> {
            return Decision.approved(person);
          }
          case "reject" -> {
            out.print("Reason (required): ");
            out.flush();
            String reason = in.readLine();
            while (reason != null && reason.isBlank()) {
              out.print("A reason is required. Reason: ");
              out.flush();
              reason = in.readLine();
            }
            if (reason == null) {
              throw new IllegalStateException("input ended before a reason was given");
            }
            return Decision.rejected(person, reason.trim());
          }
          default -> out.println("Please type approve or reject.");
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public void close() {
    console.shutdownNow();
  }
}
