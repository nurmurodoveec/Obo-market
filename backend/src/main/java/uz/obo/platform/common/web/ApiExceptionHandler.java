package uz.obo.platform.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.error.RateLimitedException;

/**
 * Turns every failure into an {@link ErrorResponse}. Exception messages, SQL and stack traces stay
 * in the server log; clients get a code, a fixed message and the request id to quote to support.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler(ApplicationException.class)
  ResponseEntity<Object> onApplicationException(ApplicationException failure, WebRequest request) {
    ResponseEntity<Object> response = respond(failure.code(), failure.getMessage(), request);
    if (failure instanceof RateLimitedException limited) {
      return ResponseEntity.status(response.getStatusCode())
          .header(HttpHeaders.RETRY_AFTER, Long.toString(limited.retryAfterSeconds()))
          .body(response.getBody());
    }
    return response;
  }

  @ExceptionHandler({
    DataAccessResourceFailureException.class,
    CannotCreateTransactionException.class
  })
  ResponseEntity<Object> onDatabaseUnavailable(Exception failure, WebRequest request) {
    log.error("Database unavailable", failure);
    return respond(ErrorCode.DATABASE_UNAVAILABLE, request);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<Object> onUnexpected(Exception failure, WebRequest request) {
    log.error("Unhandled failure", failure);
    return respond(ErrorCode.INTERNAL_ERROR, request);
  }

  /** Failures Spring MVC detects itself: unknown path, wrong method, unreadable request. */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception failure,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    // A failure of our own raised while Spring was reading the request, such as a body over the
    // size limit, arrives wrapped in Spring's "unreadable request".
    for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
      if (cause instanceof ApplicationException own) {
        return onApplicationException(own, request);
      }
    }
    if (status.is5xxServerError()) {
      log.error("Unhandled failure", failure);
      return respond(ErrorCode.INTERNAL_ERROR, request);
    }
    return respond(
        switch (status.value()) {
          case 404 -> ErrorCode.NOT_FOUND;
          case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
          case 413 -> ErrorCode.REQUEST_TOO_LARGE;
          case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
          default -> ErrorCode.INVALID_REQUEST;
        },
        request);
  }

  private static ResponseEntity<Object> respond(ErrorCode code, WebRequest request) {
    return respond(code, code.message(), request);
  }

  private static ResponseEntity<Object> respond(
      ErrorCode code, String message, WebRequest request) {
    HttpServletRequest servletRequest = ((ServletWebRequest) request).getRequest();
    String requestId = RequestIdFilter.requestId(servletRequest);
    log.warn("Request {} rejected: {} {}", requestId, statusOf(code).value(), code);
    return ResponseEntity.status(statusOf(code)).body(ErrorResponse.of(code, message, requestId));
  }

  static HttpStatus statusOf(ErrorCode code) {
    return switch (code.kind()) {
      case INVALID -> HttpStatus.BAD_REQUEST;
      case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
      case FORBIDDEN -> HttpStatus.FORBIDDEN;
      case NOT_FOUND -> HttpStatus.NOT_FOUND;
      case CONFLICT -> HttpStatus.CONFLICT;
      case TOO_LARGE -> HttpStatus.CONTENT_TOO_LARGE;
      case UNSUPPORTED_MEDIA_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
      case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
      case METHOD_NOT_ALLOWED -> HttpStatus.METHOD_NOT_ALLOWED;
      case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
      case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
    };
  }
}
