package org.enrollcheck.core.requirements;

import java.util.List;

/** requirements.yaml is invalid. Each problem names the file and the YAML path. */
public class RequirementsException extends RuntimeException {

  private final List<String> problems;

  public RequirementsException(List<String> problems) {
    super(String.join("\n", problems));
    this.problems = List.copyOf(problems);
  }

  public List<String> problems() {
    return problems;
  }
}
