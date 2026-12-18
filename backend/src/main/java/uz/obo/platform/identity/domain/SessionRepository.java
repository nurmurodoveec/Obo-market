package uz.obo.platform.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.contact.PhoneNumber;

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

  /**
   * Creates a customer account, signs it in and records the registration, all or nothing.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code ACCOUNT_CONFLICT} when the
   *     phone number already has an account
   */
  Session registerCustomer(
      String displayName,
      PhoneNumber phone,
      String passwordHash,
      String tokenHash,
      String csrfToken,
      Instant now,
      Instant expiresAt);

  /**
   * Replaces the password of the session's account: every session of the account ends, including
   * this one, and a new one starts. Empty when the session is no longer live or the account's
   * credentials changed after {@code current} was read.
   *
   * @param current the session making the change, as it was authenticated
   */
  Optional<Session> changePassword(
      Session current,
      String newPasswordHash,
      String newTokenHash,
      String newCsrfToken,
      Instant now,
      Instant expiresAt,
      Duration idleTimeout);

  /**
   * Inside the caller's transaction: locks the account and the session until the transaction ends
   * and returns the session if it is live.
   */
  Optional<Session> lockLive(String tokenHash, Instant now, Duration idleTimeout);

  /**
   * Marks the session as used at {@code now}, unless it was marked within the last {@code
   * unlessWithin}: the mark is then left as it is.
   *
   * @return {@code false} when the session is no longer live
   */
  boolean touch(String tokenHash, Instant now, Duration idleTimeout, Duration unlessWithin);

  /** Ends the session and records the sign-out. Does nothing when it has already ended. */
  void revoke(String tokenHash, Instant now);
}
