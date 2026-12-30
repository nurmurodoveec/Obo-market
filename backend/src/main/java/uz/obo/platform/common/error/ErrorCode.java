package uz.obo.platform.common.error;

/**
 * Every error the platform reports. The constant name is the stable {@code code} clients receive;
 * the message is safe to show and never contains request data.
 */
public enum ErrorCode {
  INVALID_REQUEST(Kind.INVALID, "The request is invalid"),
  UNSUPPORTED_UNIT(Kind.INVALID, "This sales unit is not allowed"),
  ROLE_UNAVAILABLE(Kind.INVALID, "Select only active existing roles"),
  INVALID_UPLOAD(Kind.INVALID, "The upload is invalid"),
  INVALID_IMAGE(Kind.INVALID, "The image content is invalid or exceeds its limits"),
  INVALID_IMPORT_FILE(Kind.INVALID, "The import file is invalid"),
  INVALID_IMPORT(
      Kind.INVALID, "The reviewed import can no longer be applied; upload the file again"),
  UZ_NAME_REQUIRED(Kind.INVALID, "An Uzbek Latin name is required"),
  CATEGORY_NOT_FOUND(Kind.INVALID, "The selected category does not exist"),
  INVALID_QUANTITY(Kind.INVALID, "Invalid domain input"),
  INVALID_MONEY(Kind.INVALID, "Invalid domain input"),
  INVALID_PACKAGING(Kind.INVALID, "Invalid domain input"),
  MISSING_PRICE(Kind.INVALID, "Invalid domain input"),
  MONEY_OVERFLOW(Kind.INVALID, "Invalid domain input"),
  INVALID_PHONE(Kind.INVALID, "Use an Uzbekistan phone number with nine national digits"),
  INVALID_CUSTOMER_PASSWORD(Kind.INVALID, "Use 6 to 128 characters, up to 256 bytes"),
  BLOCKED_CUSTOMER_PASSWORD(
      Kind.INVALID, "Choose a password that is uncommon and differs from the account phone number"),
  INVALID_PASSWORD(
      Kind.INVALID,
      "The new password must contain 12 to 128 characters and differ from the current password"),
  UNAUTHENTICATED(Kind.UNAUTHENTICATED, "Authentication is required"),
  CHECKOUT_CONTEXT_REQUIRED(Kind.UNAUTHENTICATED, "Refresh the checkout context"),
  INVALID_CREDENTIALS(Kind.UNAUTHENTICATED, "The credentials are invalid"),
  ORIGIN_INVALID(Kind.FORBIDDEN, "The request origin is not allowed"),
  CSRF_INVALID(Kind.FORBIDDEN, "The request could not be verified"),
  PASSWORD_CHANGE_REQUIRED(Kind.FORBIDDEN, "A password change is required"),
  FORBIDDEN(Kind.FORBIDDEN, "Access is forbidden"),
  NOT_FOUND(Kind.NOT_FOUND, "The resource was not found"),
  ALREADY_AUTHENTICATED(Kind.CONFLICT, "Sign out before creating another account"),
  ORDER_BUSY(Kind.CONFLICT, "The checkout is busy; retry the same request"),
  IDEMPOTENCY_CONFLICT(Kind.CONFLICT, "This request key was already used for another checkout"),
  QUOTE_USED(Kind.CONFLICT, "This checkout already created an order"),
  QUOTE_EXPIRED(Kind.CONFLICT, "Review the current checkout before submitting"),
  QUOTE_INVALID(Kind.CONFLICT, "Review the current checkout before submitting"),
  PAYMENT_QR_UNAVAILABLE(Kind.CONFLICT, "The payment QR is unavailable; review the checkout again"),
  /** Reported as {@code PAYMENT_QR_UNAVAILABLE}, the code the running system uses for both. */
  PAYMENT_QR_NOT_FOUND(Kind.NOT_FOUND, "PAYMENT_QR_UNAVAILABLE", "The payment QR is not available"),
  PAYMENT_CHECKOUT_EXPIRED(
      Kind.CONFLICT, "The checkout expired; contact the shop with your reference if you paid"),
  ORDER_STALE(Kind.CONFLICT, "The order changed; refresh before editing"),
  ORDER_TERMINAL(Kind.CONFLICT, "The order is closed"),
  ORDER_LIMIT(Kind.CONFLICT, "The order cannot be edited further"),
  ORDER_ITEMS_CHANGED(
      Kind.CONFLICT, "Corrections must include every current order line exactly once"),
  ORDER_UNCHANGED(Kind.CONFLICT, "There are no order changes to save"),
  EMPTY_ORDER(Kind.CONFLICT, "An order must contain an item; use cancellation instead"),
  STOCK_COMMITTED_CORRECTION(Kind.CONFLICT, "New-line corrections require an unconfirmed V5 order"),
  INVALID_TRANSITION(Kind.CONFLICT, "This order status transition is not allowed"),
  ORDER_NOT_PREPARED(Kind.CONFLICT, "Mark every item prepared and select its assembly source"),
  ORDER_NOT_CONFIRMED(Kind.CONFLICT, "Printing is available only for confirmed orders"),
  STOCK_ACTIVATION_REQUIRED(
      Kind.CONFLICT, "Inventory requires verified opening counts and explicit activation"),
  ACCOUNT_CONFLICT(Kind.CONFLICT, "An account with that identity already exists"),
  ACCOUNT_STALE(Kind.CONFLICT, "The account changed; refresh before saving"),
  VERSION_CONFLICT(Kind.CONFLICT, "The catalog record changed; reload it before saving"),
  CATALOG_BUSY(Kind.CONFLICT, "The catalog is busy; retry the request"),
  CATALOG_CONFLICT(Kind.CONFLICT, "A catalog record with this identity already exists"),
  CATALOG_REFERENCE_CONFLICT(Kind.CONFLICT, "A linked catalog record changed"),
  OVERRIDE_INCOMPATIBLE(
      Kind.CONFLICT, "Remove incompatible customer prices before changing the packaging type"),
  PRODUCT_ARCHIVE_REQUIRED(Kind.CONFLICT, "Archive the product before deleting it"),
  PRODUCT_IN_USE(
      Kind.CONFLICT, "This product has order history or personal prices; keep it archived"),
  CATEGORY_IN_USE(Kind.CONFLICT, "This category contains products; hide it instead"),
  IMPORT_EXPIRED(Kind.CONFLICT, "The preview expired; upload and review the file again"),
  IMPORT_CONFLICT(Kind.CONFLICT, "Products changed after the preview; review a new preview"),
  RBAC_STALE(Kind.CONFLICT, "Refresh before applying this access change"),
  RBAC_VERSION_LIMIT(Kind.CONFLICT, "An authorized operator review is required"),
  CUSTOMER_PROFILE_STALE(Kind.CONFLICT, "The customer profile changed; refresh before saving"),
  CUSTOMER_PROFILE_UNCHANGED(Kind.CONFLICT, "There are no customer profile changes to save"),
  CUSTOMER_PROFILE_LIMIT(Kind.CONFLICT, "The customer profile needs an operator review"),
  CUSTOMER_CREDENTIAL_LIMIT(Kind.CONFLICT, "The customer credentials need an operator review"),
  ACCOUNT_NOT_FOUND(Kind.NOT_FOUND, "The account was not found"),
  REQUEST_TOO_LARGE(Kind.TOO_LARGE, "The request exceeds the allowed size"),
  UNSUPPORTED_MEDIA_TYPE(Kind.UNSUPPORTED_MEDIA_TYPE, "A JSON request is required"),
  RATE_LIMITED(Kind.RATE_LIMITED, "Authentication is temporarily rate limited"),
  MEDIA_BUSY(Kind.RATE_LIMITED, "Image processing is temporarily busy"),
  IMPORT_BUSY(Kind.RATE_LIMITED, "Import processing is temporarily busy"),
  METHOD_NOT_ALLOWED(Kind.METHOD_NOT_ALLOWED, "The method is not allowed"),
  CATALOG_DATA_INVALID(Kind.INTERNAL, "Catalog data could not be displayed"),
  DATABASE_UNAVAILABLE(Kind.UNAVAILABLE, "The service is temporarily unavailable"),
  MEDIA_UNAVAILABLE(Kind.UNAVAILABLE, "Persistent image storage is unavailable"),
  PAYMENT_QR_INTEGRITY(Kind.UNAVAILABLE, "The payment image could not be verified"),
  ORDER_INTEGRITY(Kind.INTERNAL, "The order could not be loaded"),
  FINANCE_INTEGRITY(Kind.INTERNAL, "The order payments need an authorized review"),
  FINANCE_BUSY(Kind.CONFLICT, "The financial operation is busy; retry the same operation"),
  FINANCE_LIMIT(Kind.CONFLICT, "The customer account needs an authorized review"),
  FINANCE_LEGACY_REVIEW(
      Kind.CONFLICT, "Existing financial history needs an explicit review before settlement"),
  ORDER_NOT_COMPLETED(
      Kind.CONFLICT, "Only a completed or issued order can be financially recorded"),
  ORDER_SETTLED(Kind.CONFLICT, "This order has already been financially recorded"),
  INVALID_SETTLEMENT(Kind.CONFLICT, "The payment mode must match the actual paid amount"),
  GUEST_DEBT_FORBIDDEN(Kind.CONFLICT, "Guest orders require full actual payment"),
  INVALID_PAYMENT_TIME(Kind.INVALID, "Actual payment time cannot be in the future"),
  FINANCE_STALE(Kind.CONFLICT, "The customer balance changed; refresh before recording"),
  OVERPAYMENT(
      Kind.CONFLICT, "This operation would create an unsupported negative customer balance"),
  OPENING_EXISTS(Kind.CONFLICT, "Opening debt has already been recorded"),
  PAYMENT_ORDER_INVALID(
      Kind.CONFLICT, "Repayment allocation requires this customer\u2019s settled order"),
  PAYMENT_UNCHANGED(Kind.CONFLICT, "There are no payment changes to record"),
  GUEST_PAYMENT_CORRECTION_UNSUPPORTED(
      Kind.CONFLICT, "Guest amount corrections that require debt or refunds are outside v1"),
  INTERNAL_ERROR(Kind.INTERNAL, "The request could not be completed");

  /** What went wrong, independent of transport. The web layer maps it to an HTTP status. */
  public enum Kind {
    INVALID,
    UNAUTHENTICATED,
    FORBIDDEN,
    NOT_FOUND,
    CONFLICT,
    TOO_LARGE,
    UNSUPPORTED_MEDIA_TYPE,
    RATE_LIMITED,
    METHOD_NOT_ALLOWED,
    UNAVAILABLE,
    INTERNAL
  }

  private final Kind kind;
  private final String code;
  private final String message;

  ErrorCode(Kind kind, String message) {
    this(kind, null, message);
  }

  ErrorCode(Kind kind, String code, String message) {
    this.kind = kind;
    this.code = code == null ? name() : code;
    this.message = message;
  }

  /** The {@code code} clients receive; the constant's own name unless stated otherwise. */
  public String code() {
    return code;
  }

  public Kind kind() {
    return kind;
  }

  public String message() {
    return message;
  }
}
