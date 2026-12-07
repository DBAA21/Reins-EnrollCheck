package org.enrollcheck.web;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.ErrorResponse;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/**
 * Plain, actionable error bodies (UI-12): {@code {"message": "...", "problems": [...]}}. Internal details (stack
 * traces, exception text) never reach the browser (NFR-13); they go to the server log.
 */
@RestControllerAdvice
public class ApiErrors {

  private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

  public record ErrorBody(String message, List<String> problems) {}

  @ExceptionHandler(UploadException.class)
  public ResponseEntity<ErrorBody> upload(UploadException e) {
    return ResponseEntity.badRequest().body(new ErrorBody(
        e.problems().size() == 1 ? e.problems().get(0) : "The packet can't be reviewed yet.", e.problems()));
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<ErrorBody> tooLarge(MaxUploadSizeExceededException e) {
    String m = "The upload is too large. Upload fewer or smaller files.";
    return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(new ErrorBody(m, List.of(m)));
  }

  @ExceptionHandler(InvalidInputException.class)
  public ResponseEntity<ErrorBody> invalid(InvalidInputException e) {
    return ResponseEntity.badRequest().body(new ErrorBody(e.getMessage(), e.problems()));
  }

  /** 403 for a signed-in user whose role or organization doesn't allow the call (AC-04, TI-07). */
  @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
  public ResponseEntity<ErrorBody> denied(org.springframework.security.access.AccessDeniedException e) {
    String m = "Your account can't do this.";
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorBody(m, List.of(m)));
  }

  /** The database is unreachable after its retries (NFR-04): a plain message, the cause only in the log (UI-12). */
  @ExceptionHandler(org.enrollcheck.core.store.StoreUnavailableException.class)
  public ResponseEntity<ErrorBody> storeDown(org.enrollcheck.core.store.StoreUnavailableException e) {
    log.error("Store unavailable", e);
    String m = "EnrollCheck can't reach its database right now. Try again in a minute.";
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ErrorBody(m, List.of(m)));
  }

  @ExceptionHandler(ConflictException.class)
  public ResponseEntity<ErrorBody> conflict(ConflictException e) {
    return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorBody(e.getMessage(), List.of(e.getMessage())));
  }

  @ExceptionHandler(NotFoundException.class)
  public ResponseEntity<ErrorBody> notFound(NotFoundException e) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorBody(e.getMessage(), List.of(e.getMessage())));
  }

  /** A multipart body the server can't parse. */
  @ExceptionHandler(MultipartException.class)
  public ResponseEntity<ErrorBody> badMultipart(MultipartException e) {
    String m = "The upload could not be read. Try again.";
    return ResponseEntity.badRequest().body(new ErrorBody(m, List.of(m)));
  }

  /** Spring's own request errors (unknown address, wrong method, wrong content type, ...), with their status. */
  private static ResponseEntity<ErrorBody> request(ErrorResponse e) {
    var status = e.getStatusCode();
    String m = switch (status.value()) {
      case 404 -> "There is nothing at this address.";
      case 405 -> "This address doesn't accept that kind of request.";
      case 415 -> "Send the upload as a multipart form.";
      default -> "The request was not understood.";
    };
    return ResponseEntity.status(status).body(new ErrorBody(m, List.of(m)));
  }

  /**
   * A body that is not valid JSON is the caller's mistake: 400. Its parser message quotes the body, which may hold a
   * password or an API key (DR-07, LM-07), so it is neither logged nor returned.
   */
  @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
  public ResponseEntity<ErrorBody> unreadable(org.springframework.http.converter.HttpMessageNotReadableException e) {
    String m = "The request body is not valid JSON.";
    return ResponseEntity.badRequest().body(new ErrorBody(m, List.of(m)));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorBody> unexpected(Exception e) {
    if (e instanceof ErrorResponse spring) {
      return request(spring);
    }
    log.error("Unexpected error in the API", e);
    String m = "Something went wrong on the server. Try again; if it keeps happening, tell the operator.";
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ErrorBody(m, List.of(m)));
  }
}
