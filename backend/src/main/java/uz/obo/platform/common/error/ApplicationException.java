package uz.obo.platform.common.error;

/** An expected failure with a code from {@link ErrorCode}. Thrown by any layer. */
public class ApplicationException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final ErrorCode code;

  public ApplicationException(ErrorCode code) {
    this(code, code.message());
  }

  /**
   * @param message replaces the default message of {@code code}; must be safe to show to a client
   */
  public ApplicationException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  public ErrorCode code() {
    return code;
  }
}
