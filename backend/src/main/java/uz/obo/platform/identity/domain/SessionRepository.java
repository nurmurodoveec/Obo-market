package uz.obo.platform.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Sessions as stored. Every change locks the account first, so changes to one account queue up. */
public interface SessionRepository {

  Optional<Session> find(String tokenHash);

  /**
   * Starts a session and records the sign-in. Empty when the account was disabled or its
   * credentials changed after the password was checked.
   */
  Optional<Session> create(
      UUID accountId,
      int expectedCredentialVersion,
      String tokenHash,
      String csrfToken,
      Instant now,
      Instant expiresAt);

  /** Marks the session as used at {@code now}. {@code false} when it is no longer live. */
  boolean touch(String tokenHash, Instant now, Duration idleTimeout);

  /** Ends the session and records the sign-out. Does nothing when it has already ended. */
  void revoke(String tokenHash, Instant now);
}
