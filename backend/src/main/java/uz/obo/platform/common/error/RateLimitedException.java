package uz.obo.platform.common.error;

/** Too many attempts. The client may try again after {@link #retryAfterSeconds()}. */
public class RateLimitedException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  private final long retryAfterSeconds;

  public RateLimitedException(long retryAfterSeconds) {
    this(retryAfterSeconds, ErrorCode.RATE_LIMITED.message());
  }

  public RateLimitedException(long retryAfterSeconds, String message) {
    super(ErrorCode.RATE_LIMITED, message);
    this.retryAfterSeconds = retryAfterSeconds;
  }

  public long retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
