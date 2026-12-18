package uz.obo.platform.identity.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.SessionRepository;

/**
 * A session store for tests of the services around it: holds one session, remembers every mark
 * asked of it, and does nothing else.
 */
final class OneSessionStore implements SessionRepository {

  record Mark(String tokenHash, Instant now, Duration idleTimeout, Duration unlessWithin) {}

  final List<Mark> marks = new ArrayList<>();
  Session session;
  boolean stillLive = true;

  @Override
  public Optional<Session> find(String tokenHash) {
    return Optional.ofNullable(session).filter(found -> found.tokenHash().equals(tokenHash));
  }

  @Override
  public boolean touch(String tokenHash, Instant now, Duration idleTimeout, Duration unlessWithin) {
    marks.add(new Mark(tokenHash, now, idleTimeout, unlessWithin));
    return stillLive;
  }

  @Override
  public Optional<Session> create(
      UUID accountId,
      int expectedCredentialVersion,
      String tokenHash,
      String csrfToken,
      Instant now,
      Instant expiresAt) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Session registerCustomer(
      String displayName,
      PhoneNumber phone,
      String passwordHash,
      String tokenHash,
      String csrfToken,
      Instant now,
      Instant expiresAt) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Session> changePassword(
      Session current,
      String newPasswordHash,
      String newTokenHash,
      String newCsrfToken,
      Instant now,
      Instant expiresAt,
      Duration idleTimeout) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Session> lockLive(String tokenHash, Instant now, Duration idleTimeout) {
    return find(tokenHash).filter(found -> found.isLiveAt(now, idleTimeout));
  }

  @Override
  public void revoke(String tokenHash, Instant now) {
    throw new UnsupportedOperationException();
  }
}
