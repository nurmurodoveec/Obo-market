package uz.obo.platform.identity.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.AccountDirectory;
import uz.obo.platform.identity.domain.AccountFilter;
import uz.obo.platform.identity.domain.AccountFilter.CustomerKind;
import uz.obo.platform.identity.domain.NewAccount;
import uz.obo.platform.identity.domain.Role;

/**
 * Listing reads with one SQL statement; changes go through the same entities as sign-in, so the
 * account row is locked before anything about it is decided, as everywhere else in this module.
 */
@Repository
class JpaAccountDirectory implements AccountDirectory {

  private static final String ACCOUNTS =
      """
      FROM users u
      LEFT JOIN employees e ON e.user_id = u.id
      LEFT JOIN customers c ON c.user_id = u.id
      """;

  /** A customer owes money when the entries of their ledger add up to more than nothing. */
  private static final String OWES_MONEY =
      """
      c.id IN (SELECT customer_id FROM customer_ledger
               GROUP BY customer_id HAVING sum(amount_uzs) > 0)
      """;

  private static final Pattern LIKE_SPECIAL = Pattern.compile("[\\\\%_]");
  private static final Pattern PHONE_WRITING = Pattern.compile("[+0-9 ().\\-\\u00a0]+");
  private static final Pattern NOT_A_DIGIT = Pattern.compile("[^0-9]");
  private static final Pattern UUID_FORM =
      Pattern.compile(
          "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);

  private final JdbcClient jdbc;
  private final UserJpaRepository users;
  private final CustomerJpaRepository customers;
  private final EmployeeJpaRepository employees;
  private final AuditLogJpaRepository auditLog;
  private final AccountMapper mapper;

  JpaAccountDirectory(
      JdbcClient jdbc,
      UserJpaRepository users,
      CustomerJpaRepository customers,
      EmployeeJpaRepository employees,
      AuditLogJpaRepository auditLog,
      AccountMapper mapper) {
    this.jdbc = jdbc;
    this.users = users;
    this.customers = customers;
    this.employees = employees;
    this.auditLog = auditLog;
    this.mapper = mapper;
  }

  @Override
  @Transactional(readOnly = true)
  public PageResult<Account> list(AccountFilter filter, PageQuery page) {
    Map<String, Object> params = new HashMap<>();
    String where = "WHERE " + String.join(" AND ", conditions(filter, params));
    String order =
        !filter.byName()
            ? "u.created_at DESC, u.id"
            : (filter.role() == Role.CUSTOMER ? "c" : "e") + ".display_name, u.id";
    List<Account> rows =
        jdbc.sql(
                """
                SELECT u.id, u.role::text AS role, u.login, u.phone, u.password_hash, u.enabled,
                       u.must_change_password, u.credential_version,
                       e.id AS employee_id, c.id AS customer_id,
                       coalesce(e.display_name, c.display_name) AS display_name,
                       coalesce(c.wholesale_approved, false) AS wholesale_approved
                """
                    + ACCOUNTS
                    + where
                    + " ORDER BY "
                    + order
                    + " LIMIT :limit OFFSET :offset")
            .params(params)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) -> account(row))
            .list();
    long total =
        jdbc.sql("SELECT count(*) " + ACCOUNTS + where).params(params).query(Long.class).single();
    return new PageResult<>(rows, total);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Account create(NewAccount account, Account actor, Instant now) {
    String phone = account.phone() == null ? null : account.phone().value();
    boolean taken =
        phone != null ? users.existsByPhone(phone) : users.existsByLogin(account.login());
    if (taken) {
      throw new ApplicationException(ErrorCode.ACCOUNT_CONFLICT);
    }
    UserEntity user;
    try {
      user =
          users.saveAndFlush(
              UserEntity.createdByAdministrator(
                  account.role(), account.login(), phone, account.passwordHash(), now));
      if (account.role() == Role.CUSTOMER) {
        customers.saveAndFlush(
            CustomerEntity.createdByAdministrator(user.id(), account.displayName(), now));
      } else {
        employees.saveAndFlush(new EmployeeEntity(user.id(), account.displayName(), now));
      }
    } catch (DataIntegrityViolationException takenMeanwhile) {
      // Two accounts for one name at the same moment: the unique index lets one through.
      throw new ApplicationException(ErrorCode.ACCOUNT_CONFLICT);
    }
    record(
        actor,
        user,
        "AUTH_ACCOUNT_CREATED",
        "{\"role\":\"" + account.role() + "\",\"enabled\":true,\"mustChangePassword\":true}",
        now);
    return mapper.toAccount(user);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Account setEnabled(UUID accountId, boolean enabled, Account actor, Instant now) {
    UserEntity user = lockManaged(accountId);
    if (user.enabled() == enabled) {
      return mapper.toAccount(user);
    }
    requireRoomForAnotherVersion(user);
    user.setEnabled(enabled, now);
    users.saveAndFlush(user);
    record(
        actor,
        user,
        enabled ? "AUTH_ACCOUNT_ENABLED" : "AUTH_ACCOUNT_DISABLED",
        "{\"enabled\":" + enabled + ",\"credentialVersion\":" + user.credentialVersion() + "}",
        now);
    return mapper.toAccount(user);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Account setWholesaleApproved(
      UUID accountId, boolean approved, boolean expected, Account actor, Instant now) {
    // The account row is locked first, as at checkout: an approval cannot overtake an order that
    // is being priced, and the order cannot be priced on half of an approval.
    UserEntity user = lockManaged(accountId);
    CustomerEntity customer =
        Optional.of(user)
            .filter(found -> found.role() == Role.CUSTOMER)
            .flatMap(found -> customers.findByUserId(found.id()))
            .orElseThrow(() -> new ApplicationException(ErrorCode.ACCOUNT_NOT_FOUND));
    if (customer.wholesaleApproved() != expected) {
      throw new ApplicationException(ErrorCode.ACCOUNT_STALE);
    }
    if (expected == approved) {
      return mapper.toAccount(user);
    }
    customer.approveWholesale(approved);
    customers.saveAndFlush(customer);
    // Not a credential change: the customer stays signed in.
    user.touch(now);
    users.saveAndFlush(user);
    record(
        actor,
        user,
        "AUTH_CUSTOMER_WHOLESALE_CHANGED",
        "{\"wholesaleApproved\":" + approved + ",\"previousWholesaleApproved\":" + expected + "}",
        now);
    return mapper.toAccount(user);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Account resetPassword(
      UUID accountId, String temporaryPasswordHash, Account actor, Instant now) {
    UserEntity user = lockManaged(accountId);
    requireRoomForAnotherVersion(user);
    user.replaceWithTemporaryPassword(temporaryPasswordHash, now);
    users.saveAndFlush(user);
    record(
        actor,
        user,
        "AUTH_PASSWORD_RESET",
        "{\"mustChangePassword\":true,\"credentialVersion\":" + user.credentialVersion() + "}",
        now);
    return mapper.toAccount(user);
  }

  /** Locks a customer's or an employee's account. The administrator's own is out of reach here. */
  private UserEntity lockManaged(UUID accountId) {
    return users
        .lockById(accountId)
        .filter(user -> user.role() != Role.ADMIN)
        .orElseThrow(() -> new ApplicationException(ErrorCode.ACCOUNT_NOT_FOUND));
  }

  /** The credential version is a 32-bit column; an account at its end can only be replaced. */
  private static void requireRoomForAnotherVersion(UserEntity user) {
    if (user.credentialVersion() == Integer.MAX_VALUE) {
      throw new ApplicationException(ErrorCode.UNAUTHENTICATED);
    }
  }

  private void record(Account actor, UserEntity account, String action, String after, Instant now) {
    auditLog.save(
        AuditLogEntity.onUser(actor.id(), actor.role(), account.id(), action, after, now));
  }

  private static List<String> conditions(AccountFilter filter, Map<String, Object> params) {
    List<String> conditions = new ArrayList<>();
    if (filter.role() == null) {
      conditions.add("u.role IN ('EMPLOYEE', 'CUSTOMER')");
    } else {
      conditions.add("u.role = CAST(:role AS \"UserRole\")");
      params.put("role", filter.role().name());
    }
    if (filter.customerKind() != null) {
      conditions.add("c.wholesale_approved = :wholesale");
      params.put("wholesale", filter.customerKind() != CustomerKind.RETAIL);
    }
    if (filter.customerKind() == CustomerKind.DEBT) {
      conditions.add(OWES_MONEY);
    }
    if (filter.search() != null) {
      conditions.add(matching(filter.search(), params));
    }
    return conditions;
  }

  /**
   * The search text may be part of a name, a login or a phone number, a phone number written with
   * spaces and brackets, or the whole id of an account or of a customer profile.
   */
  private static String matching(String search, Map<String, Object> params) {
    List<String> any = new ArrayList<>();
    params.put("text", "%" + LIKE_SPECIAL.matcher(search).replaceAll("\\\\$0") + "%");
    any.add("u.login ILIKE :text");
    any.add("u.phone LIKE :text");
    any.add("e.display_name ILIKE :text");
    any.add("c.display_name ILIKE :text");
    String digits =
        PHONE_WRITING.matcher(search).matches() ? NOT_A_DIGIT.matcher(search).replaceAll("") : "";
    if (!digits.isEmpty()) {
      any.add("u.phone LIKE :digits");
      params.put("digits", "%" + digits + "%");
    }
    if (UUID_FORM.matcher(search).matches()) {
      any.add("u.id = :id");
      any.add("c.id = :id");
      params.put("id", UUID.fromString(search));
    }
    return "(" + String.join(" OR ", any) + ")";
  }

  private static Account account(ResultSet row) throws SQLException {
    return new Account(
        row.getObject("id", UUID.class),
        Role.valueOf(row.getString("role")),
        row.getString("login"),
        row.getString("phone"),
        row.getString("password_hash"),
        row.getBoolean("enabled"),
        row.getBoolean("must_change_password"),
        row.getInt("credential_version"),
        row.getObject("employee_id", UUID.class),
        row.getObject("customer_id", UUID.class),
        row.getString("display_name"),
        row.getBoolean("wholesale_approved"));
  }
}
