package uz.obo.platform.identity.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.AccountDirectory;
import uz.obo.platform.identity.domain.AccountFilter;
import uz.obo.platform.identity.domain.NewAccount;
import uz.obo.platform.identity.domain.PasswordHasher;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.SignInName;

/**
 * What the administrator does with other people's accounts: creating them, letting them in or
 * keeping them out, granting wholesale prices and handing out a new temporary password.
 *
 * <p>Each change is one transaction that first locks the administrator's own session, so a change
 * cannot slip through after the administrator signed out or was re-credentialed. Passwords are
 * hashed before that transaction starts: hashing is slow and must not hold a connection.
 */
@Service
public class AccountAdminService {

  /** As long as the database column. */
  static final int MAX_NAME_LENGTH = 160;

  private final AccountDirectory directory;
  private final AuthService auth;
  private final PasswordHasher passwords;
  private final PasswordWork passwordWork;
  private final TransactionTemplate transaction;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  AccountAdminService(
      AccountDirectory directory,
      AuthService auth,
      PasswordHasher passwords,
      PasswordWork passwordWork,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.directory = directory;
    this.auth = auth;
    this.passwords = passwords;
    this.passwordWork = passwordWork;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /** Customers and employees, a page at a time. */
  public PageResult<Account> list(AccountFilter filter, PageQuery page) {
    return directory.list(filter, page);
  }

  /**
   * Creates an account for an employee or a customer. A customer created here is trusted with
   * wholesale prices from the start; one who registers alone is not.
   *
   * @param role {@link Role#EMPLOYEE} or {@link Role#CUSTOMER}
   * @param typedSignInName a login name for an employee, a phone number for a customer, as typed
   * @throws ApplicationException {@code INVALID_REQUEST} when the sign-in name cannot be one;
   *     {@code ACCOUNT_CONFLICT} when it is taken
   */
  public TemporaryAccess create(
      AuthenticatedSession administrator, Role role, String displayName, String typedSignInName) {
    // Checked before the password is hashed: a typing mistake must not cost a slow hash.
    Function<String, NewAccount> account = newAccount(role, displayName, typedSignInName);
    return withTemporaryPassword(
        administrator,
        (actor, passwordHash) -> directory.create(account.apply(passwordHash), actor, now()));
  }

  public Account setEnabled(AuthenticatedSession administrator, UUID accountId, boolean enabled) {
    return asAdministrator(
        administrator, actor -> directory.setEnabled(accountId, enabled, actor, now()));
  }

  /**
   * @param expected the approval the administrator was looking at; the change is refused with
   *     {@code ACCOUNT_STALE} when it is no longer true, so two administrators' clicks cannot
   *     cancel each other unseen
   */
  public Account setWholesaleApproved(
      AuthenticatedSession administrator, UUID accountId, boolean approved, boolean expected) {
    return asAdministrator(
        administrator,
        actor -> directory.setWholesaleApproved(accountId, approved, expected, actor, now()));
  }

  public TemporaryAccess resetPassword(AuthenticatedSession administrator, UUID accountId) {
    return withTemporaryPassword(
        administrator,
        (actor, passwordHash) -> directory.resetPassword(accountId, passwordHash, actor, now()));
  }

  /** Everything about the new account except its password hash. */
  private static Function<String, NewAccount> newAccount(
      Role role, String displayName, String typedSignInName) {
    String name = displayName == null ? "" : displayName.strip();
    if (name.isEmpty() || name.length() > MAX_NAME_LENGTH || typedSignInName == null) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    if (role == Role.EMPLOYEE) {
      String login =
          SignInName.of(Role.EMPLOYEE, typedSignInName)
              .lookupValue()
              .orElseThrow(() -> new ApplicationException(ErrorCode.INVALID_REQUEST));
      return passwordHash -> NewAccount.employee(name, login, passwordHash);
    }
    if (role == Role.CUSTOMER) {
      PhoneNumber phone = phone(typedSignInName);
      return passwordHash -> NewAccount.customer(name, phone, passwordHash);
    }
    throw new ApplicationException(ErrorCode.INVALID_REQUEST);
  }

  private static PhoneNumber phone(String typed) {
    try {
      return PhoneNumber.parse(typed);
    } catch (ApplicationException notAPhoneNumber) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }

  private TemporaryAccess withTemporaryPassword(
      AuthenticatedSession administrator, BiFunction<Account, String, Account> change) {
    String password = Tokens.generate(random);
    String passwordHash = passwordWork.run(() -> passwords.hash(password));
    Account account = asAdministrator(administrator, actor -> change.apply(actor, passwordHash));
    return new TemporaryAccess(account, password);
  }

  private Account asAdministrator(
      AuthenticatedSession administrator, Function<Account, Account> change) {
    return transaction.execute(status -> {
      Account actor = auth.lockLiveSession(administrator.tokenHash()).account();
      if (actor.role() != Role.ADMIN) {
        throw new ApplicationException(ErrorCode.FORBIDDEN);
      }
      return change.apply(actor);
    });
  }

  /** The database keeps milliseconds; anything finer would not survive a round trip. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
