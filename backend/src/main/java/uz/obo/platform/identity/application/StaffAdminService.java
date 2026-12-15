package uz.obo.platform.identity.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.domain.PasswordHasher;
import uz.obo.platform.identity.domain.staff.AccessChange;
import uz.obo.platform.identity.domain.staff.Employee;
import uz.obo.platform.identity.domain.staff.Permission;
import uz.obo.platform.identity.domain.staff.StaffDirectory;
import uz.obo.platform.identity.domain.staff.StaffRole;

/**
 * The administrator managing employees and their roles.
 *
 * <p>Every operation is one serializable transaction that starts at the {@link StaffGate}; a change
 * takes the permission lock alone, so no staff operation anywhere runs on permissions that are
 * being changed. Each change needs the reason the administrator gave and the version of what they
 * were looking at.
 */
@Service
public class StaffAdminService {

  static final String NAME_TAKEN = "The name or login is already assigned";
  static final String PROVISIONING_BUSY = "Account provisioning is temporarily rate limited";

  private final StaffGate gate;
  private final StaffDirectory directory;
  private final SerializableTransactions transactions;
  private final PasswordHasher passwords;
  private final PasswordWork passwordWork;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  StaffAdminService(
      StaffGate gate,
      StaffDirectory directory,
      SerializableTransactions transactions,
      PasswordHasher passwords,
      PasswordWork passwordWork,
      Clock clock) {
    this.gate = gate;
    this.directory = directory;
    this.transactions = transactions;
    this.passwords = passwords;
    this.passwordWork = passwordWork;
    this.clock = clock;
  }

  public List<StaffRole> roles(AuthenticatedSession administrator) {
    return reading(administrator, directory::roles);
  }

  /**
   * @throws ApplicationException {@code ACCOUNT_CONFLICT} when another role has this name
   */
  public StaffRole createRole(
      AuthenticatedSession administrator,
      String name,
      List<Permission> permissions,
      String reason) {
    return changing(
        administrator, actor -> directory.createRole(name, permissions, reason, actor, now()));
  }

  /** Ends the sessions of every employee who holds the role, whatever changed about it. */
  public StaffRole updateRole(
      AuthenticatedSession administrator,
      UUID roleId,
      String name,
      List<Permission> permissions,
      boolean active,
      int expectedVersion,
      String reason) {
    return changing(
        administrator,
        actor ->
            directory.updateRole(
                roleId, name, permissions, active, expectedVersion, reason, actor, now()));
  }

  public PageResult<Employee> employees(
      AuthenticatedSession administrator, Optional<String> search, PageQuery page) {
    return reading(administrator, () -> directory.employees(search, page));
  }

  /**
   * Creates an employee without roles, so without any permission, and with a temporary password.
   *
   * @param login already in its stored, lower-case form
   */
  public EmployeeAccess createEmployee(
      AuthenticatedSession administrator, String displayName, String login, String reason) {
    return withTemporaryPassword(
        administrator,
        (actor, passwordHash) ->
            directory.createEmployee(displayName, login, passwordHash, reason, actor, now()));
  }

  public Employee updateEmployee(
      AuthenticatedSession administrator,
      UUID employeeId,
      String displayName,
      String login,
      int expectedVersion,
      String reason) {
    return changing(
        administrator,
        actor ->
            directory.updateEmployee(
                employeeId, displayName, login, expectedVersion, reason, actor, now()));
  }

  public Employee assignRoles(
      AuthenticatedSession administrator,
      UUID employeeId,
      List<String> roleIds,
      int expectedVersion,
      String reason) {
    return changing(
        administrator,
        actor -> directory.assignRoles(employeeId, roleIds, expectedVersion, reason, actor, now()));
  }

  public Employee setEnabled(
      AuthenticatedSession administrator,
      UUID employeeId,
      boolean enabled,
      int expectedVersion,
      String reason) {
    return changing(
        administrator,
        actor -> directory.setEnabled(employeeId, enabled, expectedVersion, reason, actor, now()));
  }

  public EmployeeAccess resetPassword(
      AuthenticatedSession administrator, UUID employeeId, int expectedVersion, String reason) {
    return withTemporaryPassword(
        administrator,
        (actor, passwordHash) ->
            directory.resetPassword(
                employeeId, passwordHash, expectedVersion, reason, actor, now()));
  }

  /** The audit log of one employee or one role, newest first. */
  public PageResult<AccessChange> history(
      AuthenticatedSession administrator, UUID employeeOrRoleId, PageQuery page) {
    return reading(administrator, () -> directory.history(employeeOrRoleId, page));
  }

  private EmployeeAccess withTemporaryPassword(
      AuthenticatedSession administrator, BiFunction<UUID, String, Employee> change) {
    // Hashed before the transaction: it is slow, and the permission lock must not wait for it.
    return passwordWork.run(
        () -> {
          String password = Tokens.generate(random);
          String passwordHash = passwords.hash(password);
          Employee employee = changing(administrator, actor -> change.apply(actor, passwordHash));
          return new EmployeeAccess(employee, password);
        },
        PROVISIONING_BUSY);
  }

  private <T> T reading(AuthenticatedSession administrator, Supplier<T> read) {
    return transactions.run(
        () -> {
          gate.administrator(administrator.tokenHash(), false);
          return read.get();
        },
        StaffAccessService::busy);
  }

  private <T> T changing(AuthenticatedSession administrator, Function<UUID, T> change) {
    try {
      return transactions.run(
          () -> change.apply(gate.administrator(administrator.tokenHash(), true).userId()),
          StaffAccessService::busy);
    } catch (DuplicateKeyException taken) {
      throw new ApplicationException(ErrorCode.ACCOUNT_CONFLICT, NAME_TAKEN);
    }
  }

  /** The database keeps milliseconds; anything finer would not survive a round trip. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
