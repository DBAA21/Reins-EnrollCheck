package org.enrollcheck.web;

/** A packet or other resource that does not exist; answered with 404 and the plain message. */
public class NotFoundException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public NotFoundException(String message) {
    super(message);
  }
}
