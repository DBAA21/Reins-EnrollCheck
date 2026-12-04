package org.enrollcheck.core.store;

/**
 * A store couldn't be reached or failed after its retries (NFR-04). Callers show a plain message and a retry (UI-12);
 * the cause stays in the server log, never in a response.
 */
public final class StoreUnavailableException extends RuntimeException {
  public StoreUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
