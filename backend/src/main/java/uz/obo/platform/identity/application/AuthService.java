package uz.obo.platform.identity.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.error.RateLimitedException;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.AccountRepository;
import uz.obo.platform.identity.domain.AttemptLimiter;
import uz.obo.platform.identity.domain.AttemptLimiter.Bucket;
import uz.obo.platform.identity.domain.PasswordHasher;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.SessionRepository;
import uz.obo.platform.identity.domain.SessionToken;
import uz.obo.platform.identity.domain.SignInName;

/**
 * Signing in, staying signed in and signing out.
 *
 * <p>Nothing here runs in one long database transaction: checking a password takes hundreds of
 * milliseconds on purpose, and no connection should be held while it runs.
 */
@Service
public class AuthService {

  static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(15);
  static final int ATTEMPTS_PER_ADDRESS = 30;
  static final int ATTEMPTS_PER_ACCOUNT = 5;

  private final AccountRepository accounts;
  private final SessionRepository sessions;
  private final AttemptLimiter attempts;
  private final PasswordHasher passwords;
  private final AuthSettings settings;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();
  private final Semaphore passwordChecks;

  public AuthService(
      AccountRepository accounts,
      SessionRepository sessions,
      AttemptLimiter attempts,
      PasswordHasher passwords,
      AuthSettings settings,
      Clock clock) {
    this.accounts = accounts;
    this.sessions = sessions;
    this.attempts = attempts;
    this.passwords = passwords;
    this.settings = settings;
    this.clock = clock;
    this.passwordChecks = new Semaphore(settings.concurrentPasswordChecks());
  }

  /**
   * Signs in. Every failure looks the same from outside (an unknown name, a wrong password, a
   * disabled account) and takes the same time, so nothing reveals which accounts exist.
   *
   * @param clientAddress where the request came from; attempts are limited per address and per
   *     account
   */
  public IssuedSession signIn(Role role, String typedName, String password, String clientAddress) {
    Instant now = now();
    SignInName name = SignInName.of(role, typedName);
    AttemptLimiter.Decision decision =
        attempts.record(
            List.of(
                new Bucket(SessionToken.sha256("ip:" + clientAddress), ATTEMPTS_PER_ADDRESS),
                new Bucket(
                    SessionToken.sha256("identity:" + role + ":" + name.value()),
                    ATTEMPTS_PER_ACCOUNT)),
            ATTEMPT_WINDOW,
            now);
    if (!decision.allowed()) {
      throw new RateLimitedException(decision.retryAfterSeconds());
    }

    Optional<Account> account =
        name.lookupValue()
            .flatMap(value -> accounts.findBySignInName(role, value))
            .filter(found -> found.role() == role && found.canSignIn());
    if (!passwordMatches(account, password)) {
      throw new ApplicationException(ErrorCode.INVALID_CREDENTIALS);
    }

    String token = SessionToken.generate(random);
    return sessions
        .create(
            account.get().id(),
            account.get().credentialVersion(),
            SessionToken.sha256(token),
            SessionToken.generate(random),
            now,
            now.plus(settings.sessionLifetime()))
        .map(session -> new IssuedSession(token, session))
        .orElseThrow(() -> new ApplicationException(ErrorCode.INVALID_CREDENTIALS));
  }

  /**
   * Checks the session token a request carries and marks the session as used.
   *
   * @param token the cookie value, or {@code null} when there is none
   * @param allowedRoles empty for any role
   * @param allowPasswordChange whether a user who must change a temporary password is let through
   */
  public AuthenticatedSession authenticate(
      String token, Set<Role> allowedRoles, boolean allowPasswordChange) {
    if (!SessionToken.isWellFormed(token)) {
      throw unauthenticated();
    }
    Instant now = now();
    String tokenHash = SessionToken.sha256(token);
    Session session =
        sessions
            .find(tokenHash)
            .filter(found -> found.isLiveAt(now, settings.idleTimeout()))
            .orElseThrow(AuthService::unauthenticated);
    if (session.account().mustChangePassword() && !allowPasswordChange) {
      throw new ApplicationException(ErrorCode.PASSWORD_CHANGE_REQUIRED);
    }
    if (!allowedRoles.isEmpty() && !allowedRoles.contains(session.account().role())) {
      throw new ApplicationException(ErrorCode.FORBIDDEN);
    }
    if (!sessions.touch(tokenHash, now, settings.idleTimeout())) {
      throw unauthenticated();
    }
    return new AuthenticatedSession(session);
  }

  /** Checks the CSRF token a changing request carries against the session's own. */
  public void requireCsrfToken(AuthenticatedSession session, String supplied) {
    if (!SessionToken.isWellFormed(supplied)
        || !SessionToken.matches(session.session().csrfToken(), supplied)) {
      throw new ApplicationException(ErrorCode.CSRF_INVALID);
    }
  }

  public void signOut(AuthenticatedSession session) {
    sessions.revoke(session.session().tokenHash(), now());
  }

  private boolean passwordMatches(Optional<Account> account, String password) {
    if (!passwordChecks.tryAcquire()) {
      throw new RateLimitedException(1);
    }
    try {
      if (account.isEmpty()) {
        passwords.verifyNothing(password);
        return false;
      }
      return passwords.verify(account.get().passwordHash(), password);
    } finally {
      passwordChecks.release();
    }
  }

  /** The database keeps milliseconds; anything finer would not survive a round trip. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }

  private static ApplicationException unauthenticated() {
    return new ApplicationException(ErrorCode.UNAUTHENTICATED);
  }
}
