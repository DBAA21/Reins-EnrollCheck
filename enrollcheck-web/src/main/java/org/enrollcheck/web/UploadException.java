package org.enrollcheck.web;

import java.util.List;

/** An upload the app refuses before any review starts (FR-01, UI-02). Each problem is a plain sentence for staff. */
public class UploadException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final List<String> problems;

  public UploadException(List<String> problems) {
    super(String.join(" ", problems));
    this.problems = List.copyOf(problems);
  }

  public UploadException(String problem) {
    this(List.of(problem));
  }

  public List<String> problems() {
    return problems;
  }
}
