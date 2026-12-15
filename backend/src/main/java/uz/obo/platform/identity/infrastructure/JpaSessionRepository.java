package uz.obo.platform.identity.infrastructure;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.SessionRepository;

/**
 * Lock order is always the account row, then the session row. Signing in, signing out and (later)
 * changing a password therefore never deadlock, and each sees the other's finished result.
 */
@Repository
class JpaSessionRepository implements SessionRepository {

  private final AuthSessionJpaRepository sessions;
  private final UserJpaRepository users;
  private final AuditLogJpaRepository auditLog;
  private final AccountMapper mapper;

  JpaSessionRepository(
      AuthSessionJpaRepository sessions,
      UserJpaRepository users,
      AuditLogJpaRepository auditLog,
      AccountMapper mapper) {
    this.sessions = sessions;
    this.users = users;
    this.auditLog = auditLog;
    this.mapper = mapper;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Session> find(String tokenHash) {
    return sessions.findByTokenHash(tokenHash).flatMap(this::toSession);
  }

  @Override
  @Transactional
  public Optional<Session> create(
      UUID accountId,
      int expectedCredentialVersion,
      String tokenHash,
      String csrfToken,
      Instant now,
      Instant expiresAt) {
    Optional<UserEntity> user =
        users
            .lockById(accountId)
            .filter(locked ->
                locked.enabled() && locked.credentialVersion() == expectedCredentialVersion);
    if (user.isEmpty()) {
      return Optional.empty();
    }
    AuthSessionEntity session =
        sessions.save(
            new AuthSessionEntity(
                tokenHash, csrfToken, accountId, expectedCredentialVersion, now, expiresAt));
    auditLog.save(
        AuditLogEntity.ofUser(
            user.get(),
            "AUTH_LOGIN",
            "{\"credentialVersion\":" + expectedCredentialVersion + "}",
            now));
    return Optional.of(toSession(session, user.get()));
  }

  @Override
  @Transactional
  public boolean touch(String tokenHash, Instant now, Duration idleTimeout) {
    Optional<AuthSessionEntity> session = lockAccountThenSession(tokenHash);
    if (session.flatMap(this::toSession).filter(s -> s.isLiveAt(now, idleTimeout)).isEmpty()) {
      return false;
    }
    session.get().seenAt(now);
    return true;
  }

  @Override
  @Transactional
  public void revoke(String tokenHash, Instant now) {
    lockAccountThenSession(tokenHash)
        .filter(session -> session.revoke(now))
        .flatMap(session -> users.findById(session.userId()))
        .ifPresent(user -> auditLog.save(AuditLogEntity.ofUser(user, "AUTH_LOGOUT", "{}", now)));
  }

  private Optional<AuthSessionEntity> lockAccountThenSession(String tokenHash) {
    return sessions
        .findUserIdByTokenHash(tokenHash)
        .flatMap(users::lockById)
        .flatMap(account -> sessions.lockByTokenHash(tokenHash));
  }

  private Optional<Session> toSession(AuthSessionEntity session) {
    return users.findById(session.userId()).map(user -> toSession(session, user));
  }

  private Session toSession(AuthSessionEntity session, UserEntity user) {
    return new Session(
        session.tokenHash(),
        session.csrfToken(),
        mapper.toAccount(user),
        session.credentialVersion(),
        session.createdAt(),
        session.lastSeenAt(),
        session.expiresAt(),
        session.revokedAt());
  }
}
