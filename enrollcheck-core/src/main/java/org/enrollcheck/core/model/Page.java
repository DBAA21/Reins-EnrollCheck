package org.enrollcheck.core.model;

import java.util.Objects;

/** The text of one page of a document. Page numbers start at 1. */
public record Page(int number, String text) {
  public Page {
    if (number < 1) {
      throw new IllegalArgumentException("page number must be >= 1: " + number);
    }
    Objects.requireNonNull(text, "text");
  }
}
