package org.enrollcheck.testkit;

import java.nio.file.Path;
import java.util.List;

/**
 * The result of one offline review: the session status ({@code COMPLETED}, {@code FAILED}, ...), the
 * findings with their final status, and where report.json and the trajectory were written.
 */
public record PacketRun(String status, String error, List<FoundIssue> findings, Path trajectory) {

  public PacketRun {
    findings = List.copyOf(findings);
  }
}
