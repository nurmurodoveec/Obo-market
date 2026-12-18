package uz.obo.platform.identity.infrastructure;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.SessionRepository;

/**
 * Lock order is always the account row, then the session row. Signing in, signing out and changing
 * a password therefore never deadlock, and each sees the other's finished result.
 */
@Repository
class JpaSessionRepository implements SessionRepository {

  private final AuthSessionJpaRepository sessions;
  private final UserJpaRepository users;
  private final CustomerJpaRepository customers;
  private final AuditLogJpaRepository auditLog;
  private final AccountMapper mapper;

  JpaSessionRepository(
      AuthSessionJpaRepository sessions,
      UserJpaRepository users,
      CustomerJpaRepository customers,
      AuditLogJpaRepository auditLog,
      AccountMapper mapper) {
    this.sessions = sessions;
    this.users = users;
    this.customers = customers;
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
  public Session registerCustomer(
      String displayName,
      PhoneNumber phone,
      String passwordHash,
      String tokenHash,
      String csrfToken,
      Instant now,
      Instant expiresAt) {
    if (users.existsByPhone(phone.value())) {
      throw new ApplicationException(ErrorCode.ACCOUNT_CONFLICT);
    }
    UserEntity user;
    try {
      user = users.saveAndFlush(UserEntity.newCustomer(phone.value(), passwordHash, now));
      customers.saveAndFlush(new CustomerEntity(user.id(), displayName, now));
    } catch (DataIntegrityViolationException takenMeanwhile) {
      // Two registrations for one phone at the same moment: the unique index lets one through.
      throw new ApplicationException(ErrorCode.ACCOUNT_CONFLICT);
    }
    AuthSessionEntity session =
        sessions.save(new AuthSessionEntity(tokenHash, csrfToken, user.id(), 1, now, expiresAt));
    auditLog.save(
        AuditLogEntity.ofUser(
            user,
            "AUTH_CUSTOMER_REGISTERED",
            "{\"role\":\"CUSTOMER\",\"enabled\":true,\"mustChangePassword\":false,"
                + "\"wholesaleApproved\":false,\"phoneVerified\":false}",
            now));
    return toSession(session, user);
  }

  @Override
  @Transactional
  public Optional<Session> changePassword(
      Session current,
      String newPasswordHash,
      String newTokenHash,
      String newCsrfToken,
      Instant now,
      Instant expiresAt,
      Duration idleTimeout) {
    Optional<AuthSessionEntity> locked = lockAccountThenSession(current.tokenHash());
    if (locked.flatMap(this::toSession).filter(s -> s.isLiveAt(now, idleTimeout)).isEmpty()) {
      return Optional.empty();
    }
    UserEntity user = users.findById(locked.get().userId()).orElseThrow();
    boolean unchanged =
        user.credentialVersion() == current.account().credentialVersion()
            && Objects.equals(user.passwordHash(), current.account().passwordHash());
    if (!unchanged || user.credentialVersion() == Integer.MAX_VALUE) {
      return Optional.empty();
    }
    user.replacePassword(newPasswordHash, now);
    // Written before the new session exists: the database ends every session of the account
    // the moment its credential version changes.
    users.saveAndFlush(user);
    AuthSessionEntity session =
        sessions.save(
            new AuthSessionEntity(
                newTokenHash, newCsrfToken, user.id(), user.credentialVersion(), now, expiresAt));
    auditLog.save(
        AuditLogEntity.ofUser(
            user,
            "AUTH_PASSWORD_CHANGED",
            "{\"credentialVersion\":" + user.credentialVersion() + ",\"mustChangePassword\":false}",
            now));
    return Optional.of(toSession(session, user));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Session> lockLive(String tokenHash, Instant now, Duration idleTimeout) {
    return lockAccountThenSession(tokenHash)
        .flatMap(this::toSession)
        .filter(session -> session.isLiveAt(now, idleTimeout));
  }

  @Override
  @Transactional
  public boolean touch(String tokenHash, Instant now, Duration idleTimeout, Duration unlessWithin) {
    Optional<AuthSessionEntity> session = lockAccountThenSession(tokenHash);
    Optional<Session> live =
        session.flatMap(this::toSession).filter(s -> s.isLiveAt(now, idleTimeout));
    if (live.isEmpty()) {
      return false;
    }
    // Requests that arrived together all ask; under the lock only the first still needs to write.
    if (!live.get().markedUsedWithin(unlessWithin, now)) {
      session.get().seenAt(now);
    }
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
