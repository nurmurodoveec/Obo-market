package uz.obo.platform.common.web;

import uz.obo.platform.common.error.ErrorCode;

/** The one shape every error leaves the API in. */
public record ErrorResponse(Error error) {

  public record Error(String code, String message, String requestId) {}

  static ErrorResponse of(ErrorCode code, String message, String requestId) {
    return new ErrorResponse(new Error(code.code(), message, requestId));
  }
}
