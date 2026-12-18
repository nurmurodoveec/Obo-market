package uz.obo.platform.identity.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * One sign-in on one device.
 *
 * @param tokenHash SHA-256 of the session token
 * @param csrfToken sent back by the browser in a header with every change it requests
 * @param credentialVersion the account's credential version when the session was created
 * @param expiresAt the session ends here however active it is
 * @param revokedAt set when the user signs out or the credentials change
 */
public record Session(
    String tokenHash,
    String csrfToken,
    Account account,
    int credentialVersion,
    Instant createdAt,
    Instant lastSeenAt,
    Instant expiresAt,
    Instant revokedAt) {

  /**
   * Whether the session may still be used: not revoked, its account enabled and unchanged, not past
   * its end, and used within the last {@code idleTimeout}.
   */
  public boolean isLiveAt(Instant now, Duration idleTimeout) {
    return revokedAt == null
        && account.enabled()
        && credentialVersion == account.credentialVersion()
        && !createdAt.isAfter(now)
        && expiresAt.isAfter(now)
        && lastSeenAt.plus(idleTimeout).isAfter(now);
  }

  /** Whether the session was marked as used within the last {@code span}. */
  public boolean markedUsedWithin(Duration span, Instant now) {
    return lastSeenAt.plus(span).isAfter(now);
  }
}
