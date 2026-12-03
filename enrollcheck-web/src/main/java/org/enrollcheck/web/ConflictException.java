package org.enrollcheck.web;

/** A request that clashes with the packet's current state; answered with 409 and the plain message. */
public class ConflictException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public ConflictException(String message) {
    super(message);
  }
}
