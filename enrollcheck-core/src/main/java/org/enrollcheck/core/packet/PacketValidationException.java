package org.enrollcheck.core.packet;

import java.util.List;

/** A packet that can't be reviewed. Raised before any session starts or any LLM call (FR-01). */
public class PacketValidationException extends Exception {

  private final List<String> problems;

  public PacketValidationException(List<String> problems) {
    super("invalid packet: " + String.join("; ", problems));
    this.problems = List.copyOf(problems);
  }

  public List<String> problems() {
    return problems;
  }
}
