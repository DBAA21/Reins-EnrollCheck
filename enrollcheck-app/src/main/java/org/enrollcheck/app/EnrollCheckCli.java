package org.enrollcheck.app;

import picocli.CommandLine;
import picocli.CommandLine.Command;

/** {@code enrollcheck <command>}. M1 ships {@code review}; {@code ingest} and {@code eval} come in M2/M3. */
@Command(
    name = "enrollcheck",
    mixinStandardHelpOptions = true,
    version = "enrollcheck 0.1.0",
    description = "Reviews a document packet against a plugin's requirements.",
    subcommands = {ReviewCommand.class})
public final class EnrollCheckCli implements Runnable {

  @Override
  public void run() {
    CommandLine.usage(this, System.out);
  }

  public static void main(String[] args) {
    System.exit(new CommandLine(new EnrollCheckCli()).execute(args));
  }
}
