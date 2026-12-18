package uz.obo.platform.identity.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.error.RateLimitedException;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.AccountRepository;
import uz.obo.platform.identity.domain.AttemptLimiter;
import uz.obo.platform.identity.domain.AttemptLimiter.Bucket;
import uz.obo.platform.identity.domain.CommonPasswords;
import uz.obo.platform.identity.domain.PasswordHasher;
import uz.obo.platform.identity.domain.PasswordPolicy;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.SessionRepository;
import uz.obo.platform.identity.domain.SignInName;

/**
 * Signing in, staying signed in, signing out, registering and changing a password.
 *
 * <p>Nothing here runs in one long database transaction: checking a password takes hundreds of
 * milliseconds on purpose, and no connection should be held while it runs.
 */
@Service
public class AuthService {

  static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(15);
  static final int ATTEMPTS_PER_ADDRESS = 30;
  static final int ATTEMPTS_PER_ACCOUNT = 5;
  static final int REGISTRATIONS_PER_ADDRESS = 6;
  static final int REGISTRATIONS_PER_PHONE = 3;

  private final AccountRepository accounts;
  private final SessionRepository sessions;
  private final AttemptLimiter attempts;
  private final PasswordHasher passwords;
  private final CommonPasswords commonPasswords;
  private final AuthSettings settings;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();
  private final PasswordWork passwordWork;

  public AuthService(
      AccountRepository accounts,
      SessionRepository sessions,
      AttemptLimiter attempts,
      PasswordHasher passwords,
      CommonPasswords commonPasswords,
      AuthSettings settings,
      PasswordWork passwordWork,
      Clock clock) {
    this.accounts = accounts;
    this.sessions = sessions;
    this.attempts = attempts;
    this.passwords = passwords;
    this.commonPasswords = commonPasswords;
    this.settings = settings;
    this.clock = clock;
    this.passwordWork = passwordWork;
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
    countAttempt(
        new Bucket(Tokens.sha256("ip:" + clientAddress), ATTEMPTS_PER_ADDRESS),
        new Bucket(Tokens.sha256("identity:" + role + ":" + name.value()), ATTEMPTS_PER_ACCOUNT),
        now,
        ErrorCode.RATE_LIMITED.message());

    Optional<Account> account =
        name.lookupValue()
            .flatMap(value -> accounts.findBySignInName(role, value))
            .filter(found -> found.role() == role && found.canSignIn());
    if (!slowly(() -> matches(account.map(Account::passwordHash), password))) {
      throw new ApplicationException(ErrorCode.INVALID_CREDENTIALS);
    }

    String token = Tokens.generate(random);
    return sessions
        .create(
            account.get().id(),
            account.get().credentialVersion(),
            Tokens.sha256(token),
            Tokens.generate(random),
            now,
            now.plus(settings.sessionLifetime()))
        .map(session -> new IssuedSession(token, session))
        .orElseThrow(() -> new ApplicationException(ErrorCode.INVALID_CREDENTIALS));
  }

  /**
   * Checks the session token a request carries and marks the session as used, unless it was marked
   * a moment ago ({@link AuthSettings#usedMarkInterval}).
   *
   * @param token the cookie value, or {@code null} when there is none
   * @param allowedRoles empty for any role
   * @param allowPasswordChange whether a user who must change a temporary password is let through
   */
  public AuthenticatedSession authenticate(
      String token, Set<Role> allowedRoles, boolean allowPasswordChange) {
    if (!Tokens.isWellFormed(token)) {
      throw unauthenticated();
    }
    Instant now = now();
    String tokenHash = Tokens.sha256(token);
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
    // Asked without the lock first, so that most requests take no lock at all.
    Duration markEvery = settings.usedMarkInterval();
    if (!session.markedUsedWithin(markEvery, now)
        && !sessions.touch(tokenHash, now, settings.idleTimeout(), markEvery)) {
      throw unauthenticated();
    }
    return new AuthenticatedSession(session);
  }

  /**
   * For a change a signed-in user makes inside one database transaction: checks again that the
   * session is live and keeps the account and the session locked until the transaction ends, so
   * neither can be disabled, signed out or re-credentialed halfway through.
   */
  public AuthenticatedSession lockLiveSession(String tokenHash) {
    Session session =
        sessions
            .lockLive(tokenHash, now(), settings.idleTimeout())
            .orElseThrow(AuthService::unauthenticated);
    if (session.account().mustChangePassword()) {
      throw new ApplicationException(ErrorCode.PASSWORD_CHANGE_REQUIRED);
    }
    return new AuthenticatedSession(session);
  }

  /**
   * {@link #lockLiveSession} for a change only the administrator may make.
   *
   * @throws ApplicationException also {@code FORBIDDEN}, for anyone else
   */
  public AuthenticatedSession lockLiveAdministrator(String tokenHash) {
    AuthenticatedSession session = lockLiveSession(tokenHash);
    if (session.account().role() != Role.ADMIN) {
      throw new ApplicationException(ErrorCode.FORBIDDEN);
    }
    return session;
  }

  /** Checks the CSRF token a changing request carries against the session's own. */
  public void requireCsrfToken(AuthenticatedSession session, String supplied) {
    if (!Tokens.isWellFormed(supplied)
        || !Tokens.matches(session.session().csrfToken(), supplied)) {
      throw new ApplicationException(ErrorCode.CSRF_INVALID);
    }
  }

  public void signOut(AuthenticatedSession session) {
    sessions.revoke(session.session().tokenHash(), now());
  }

  /**
   * Creates a customer account and signs it in. The phone number is not verified: it identifies the
   * account, nothing more.
   *
   * @param typedPhone the phone number as the customer wrote it
   */
  public IssuedSession registerCustomer(
      String displayName, String typedPhone, String password, String clientAddress) {
    Instant now = now();
    Optional<PhoneNumber> phone = parsePhone(typedPhone);
    // Counted before anything is validated, so guessing which numbers are taken is limited too.
    countAttempt(
        new Bucket(Tokens.sha256("registration:ip:" + clientAddress), REGISTRATIONS_PER_ADDRESS),
        new Bucket(
            Tokens.sha256(
                "registration:phone:" + phone.map(PhoneNumber::value).orElse(typedPhone.strip())),
            REGISTRATIONS_PER_PHONE),
        now,
        "Registration is temporarily rate limited");
    PhoneNumber validPhone =
        phone.orElseThrow(() -> new ApplicationException(ErrorCode.INVALID_PHONE));
    requireAcceptableCustomerPassword(password, validPhone);

    String passwordHash = slowly(() -> passwords.hash(password));
    String token = Tokens.generate(random);
    Session session =
        sessions.registerCustomer(
            displayName.strip(),
            validPhone,
            passwordHash,
            Tokens.sha256(token),
            Tokens.generate(random),
            now,
            now.plus(settings.sessionLifetime()));
    return new IssuedSession(token, session);
  }

  /**
   * Replaces the signed-in user's password. Every session of the account ends and a new one is
   * returned for this browser, so a password change also signs out anyone else who was in.
   */
  public IssuedSession changePassword(
      AuthenticatedSession session,
      String currentPassword,
      String newPassword,
      String clientAddress) {
    Account account = session.account();
    requireAcceptableNewPassword(account, currentPassword, newPassword);
    countAttempt(
        new Bucket(Tokens.sha256("password-change:ip:" + clientAddress), ATTEMPTS_PER_ADDRESS),
        new Bucket(Tokens.sha256("password-change:user:" + account.id()), ATTEMPTS_PER_ACCOUNT),
        now(),
        ErrorCode.RATE_LIMITED.message());
    if (!slowly(() -> matches(Optional.ofNullable(account.passwordHash()), currentPassword))) {
      throw new ApplicationException(ErrorCode.INVALID_CREDENTIALS);
    }

    String newHash = slowly(() -> passwords.hash(newPassword));
    Instant now = now();
    String token = Tokens.generate(random);
    return sessions
        .changePassword(
            session.session(),
            newHash,
            Tokens.sha256(token),
            Tokens.generate(random),
            now,
            now.plus(settings.sessionLifetime()),
            settings.idleTimeout())
        .map(rotated -> new IssuedSession(token, rotated))
        .orElseThrow(AuthService::unauthenticated);
  }

  private void requireAcceptableNewPassword(Account account, String current, String next) {
    if (account.role() == Role.CUSTOMER) {
      requireAcceptableCustomerPassword(next, new PhoneNumber(account.phone()));
      if (current.equals(next)) {
        throw new ApplicationException(
            ErrorCode.INVALID_CUSTOMER_PASSWORD, "Choose a different Customer password");
      }
    } else if (!PasswordPolicy.hasAcceptableLength(next, PasswordPolicy.STAFF_MIN_LENGTH)
        || current.equals(next)) {
      throw new ApplicationException(ErrorCode.INVALID_PASSWORD);
    }
  }

  private void requireAcceptableCustomerPassword(String password, PhoneNumber phone) {
    if (!PasswordPolicy.hasAcceptableLength(password, PasswordPolicy.CUSTOMER_MIN_LENGTH)) {
      throw new ApplicationException(ErrorCode.INVALID_CUSTOMER_PASSWORD);
    }
    if (PasswordPolicy.isPhoneNumber(password, phone) || commonPasswords.contains(password)) {
      throw new ApplicationException(ErrorCode.BLOCKED_CUSTOMER_PASSWORD);
    }
  }

  private static Optional<PhoneNumber> parsePhone(String typed) {
    try {
      return Optional.of(PhoneNumber.parse(typed));
    } catch (ApplicationException notAPhoneNumber) {
      return Optional.empty();
    }
  }

  private void countAttempt(Bucket perAddress, Bucket perSubject, Instant now, String message) {
    AttemptLimiter.Decision decision =
        attempts.record(List.of(perAddress, perSubject), ATTEMPT_WINDOW, now);
    if (!decision.allowed()) {
      throw new RateLimitedException(decision.retryAfterSeconds(), message);
    }
  }

  /** Checks a password, or does the same amount of work when there is no hash to check against. */
  private boolean matches(Optional<String> passwordHash, String password) {
    if (passwordHash.isEmpty()) {
      passwords.verifyNothing(password);
      return false;
    }
    return passwords.verify(passwordHash.get(), password);
  }

  private <T> T slowly(Supplier<T> hashing) {
    return passwordWork.run(hashing);
  }

  /** The database keeps milliseconds; anything finer would not survive a round trip. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }

  private static ApplicationException unauthenticated() {
    return new ApplicationException(ErrorCode.UNAUTHENTICATED);
  }
}
