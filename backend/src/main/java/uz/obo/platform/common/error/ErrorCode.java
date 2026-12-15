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
  NOT_FOUND(Kind.NOT_FOUND, "The resource was not found"),
  METHOD_NOT_ALLOWED(Kind.METHOD_NOT_ALLOWED, "The method is not allowed"),
  CATALOG_DATA_INVALID(Kind.INTERNAL, "Catalog data could not be displayed"),
  DATABASE_UNAVAILABLE(Kind.UNAVAILABLE, "The service is temporarily unavailable"),
  INTERNAL_ERROR(Kind.INTERNAL, "The request could not be completed");

  /** What went wrong, independent of transport. The web layer maps it to an HTTP status. */
  public enum Kind {
    INVALID,
    NOT_FOUND,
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
