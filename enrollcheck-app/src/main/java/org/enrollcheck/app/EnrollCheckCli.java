package org.enrollcheck.app;

import picocli.CommandLine;
import picocli.CommandLine.Command;

/** {@code enrollcheck <command>}: {@code review}, {@code ingest} and {@code generate}; {@code eval} comes later in M2. */
@Command(
    name = "enrollcheck",
    mixinStandardHelpOptions = true,
    version = "enrollcheck 0.1.0",
    description = "Reviews a document packet against a plugin's requirements.",
    subcommands = {ReviewCommand.class, IngestCommand.class, GenerateCommand.class})
public final class EnrollCheckCli implements Runnable {

  @Override
  public void run() {
    CommandLine.usage(this, System.out);
  }

  public static void main(String[] args) {
    System.exit(new CommandLine(new EnrollCheckCli()).execute(args));
  }
}
