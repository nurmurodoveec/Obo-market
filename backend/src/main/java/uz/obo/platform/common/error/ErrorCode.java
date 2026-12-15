package uz.obo.platform.common.error;

/**
 * Every error the platform reports. The constant name is the stable {@code code} clients receive;
 * the message is safe to show and never contains request data.
 */
public enum ErrorCode {
  INVALID_REQUEST(Kind.INVALID, "The request is invalid"),
  UNSUPPORTED_UNIT(Kind.INVALID, "This sales unit is not allowed"),
  INVALID_QUANTITY(Kind.INVALID, "Invalid domain input"),
  INVALID_MONEY(Kind.INVALID, "Invalid domain input"),
  INVALID_PACKAGING(Kind.INVALID, "Invalid domain input"),
  MISSING_PRICE(Kind.INVALID, "Invalid domain input"),
  MONEY_OVERFLOW(Kind.INVALID, "Invalid domain input"),
  INVALID_PHONE(Kind.INVALID, "Use an Uzbekistan phone number with nine national digits"),
  UNAUTHENTICATED(Kind.UNAUTHENTICATED, "Authentication is required"),
  INVALID_CREDENTIALS(Kind.UNAUTHENTICATED, "The credentials are invalid"),
  ORIGIN_INVALID(Kind.FORBIDDEN, "The request origin is not allowed"),
  CSRF_INVALID(Kind.FORBIDDEN, "The request could not be verified"),
  PASSWORD_CHANGE_REQUIRED(Kind.FORBIDDEN, "A password change is required"),
  FORBIDDEN(Kind.FORBIDDEN, "Access is forbidden"),
  NOT_FOUND(Kind.NOT_FOUND, "The resource was not found"),
  UNSUPPORTED_MEDIA_TYPE(Kind.UNSUPPORTED_MEDIA_TYPE, "A JSON request is required"),
  RATE_LIMITED(Kind.RATE_LIMITED, "Authentication is temporarily rate limited"),
  METHOD_NOT_ALLOWED(Kind.METHOD_NOT_ALLOWED, "The method is not allowed"),
  CATALOG_DATA_INVALID(Kind.INTERNAL, "Catalog data could not be displayed"),
  DATABASE_UNAVAILABLE(Kind.UNAVAILABLE, "The service is temporarily unavailable"),
  INTERNAL_ERROR(Kind.INTERNAL, "The request could not be completed");

  /** What went wrong, independent of transport. The web layer maps it to an HTTP status. */
  public enum Kind {
    INVALID,
    UNAUTHENTICATED,
    FORBIDDEN,
    NOT_FOUND,
    UNSUPPORTED_MEDIA_TYPE,
    RATE_LIMITED,
    METHOD_NOT_ALLOWED,
    UNAVAILABLE,
    INTERNAL
  }

  private final Kind kind;
  private final String message;

  ErrorCode(Kind kind, String message) {
    this.kind = kind;
    this.message = message;
  }

  public Kind kind() {
    return kind;
  }

  public String message() {
    return message;
  }
}
