package org.enrollcheck.web;

import java.util.List;

/** A request with fields that can't be used: 400 with one plain sentence per field (UI-12). */
public class InvalidInputException extends RuntimeException {

  private final List<String> problems;

  public InvalidInputException(List<String> problems) {
    super(problems.size() == 1 ? problems.get(0) : "Some fields need attention.");
    this.problems = List.copyOf(problems);
  }

  public List<String> problems() {
    return problems;
  }
}
