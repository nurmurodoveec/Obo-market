package uz.obo.platform.common.error;

/** Too many attempts. The client may try again after {@link #retryAfterSeconds()}. */
public class RateLimitedException extends ApplicationException {

  private static final long serialVersionUID = 1L;

  private final long retryAfterSeconds;

  public RateLimitedException(long retryAfterSeconds) {
    super(ErrorCode.RATE_LIMITED);
    this.retryAfterSeconds = retryAfterSeconds;
  }

  public long retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
