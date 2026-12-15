package uz.obo.platform.identity.domain.staff;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/**
 * Employees, their roles and what those roles allow, as stored.
 *
 * <p>Everything here runs inside the caller's transaction. A change takes the version the caller
 * decided on and fails with {@code RBAC_STALE} when it is no longer current; it writes a line to
 * the audit log in the name of {@code actorId} with the caller's {@code reason}. A change to what
 * an employee may do ends that employee's sessions.
 */
public interface StaffDirectory {

  /**
   * Orders permission changes against everything that relies on permissions, until the transaction
   * ends: any number of readers together, or one writer alone. Take it before any other lock.
   *
   * @param forChange {@code true} for a writer
   */
  void lockPermissions(boolean forChange);

  /**
   * What the employee's active roles allow together.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code FORBIDDEN} when the database
   *     holds a permission this code does not know: better no access than a guess
   */
  List<Permission> permissionsOf(UUID employeeId);

  /** Every role, by name. */
  List<StaffRole> roles();

  StaffRole createRole(
      String name, List<Permission> permissions, String reason, UUID actorId, Instant now);

  /** Replaces a role's name, state and permissions. Ends the sessions of everyone who holds it. */
  StaffRole updateRole(
      UUID roleId,
      String name,
      List<Permission> permissions,
      boolean active,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now);

  /**
   * @param search part of a name or a login; empty for everyone
   */
  PageResult<Employee> employees(Optional<String> search, PageQuery page);

  Employee createEmployee(
      String displayName,
      String login,
      String passwordHash,
      String reason,
      UUID actorId,
      Instant now);

  /** Renames an employee. A new login ends the employee's sessions. */
  Employee updateEmployee(
      UUID employeeId,
      String displayName,
      String login,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now);

  /**
   * Replaces the roles an employee holds.
   *
   * @param roleIds as the caller wrote them
   * @throws uz.obo.platform.common.error.ApplicationException {@code ROLE_UNAVAILABLE} unless every
   *     id is an active role
   */
  Employee assignRoles(
      UUID employeeId,
      List<String> roleIds,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now);

  Employee setEnabled(
      UUID employeeId,
      boolean enabled,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now);

  Employee resetPassword(
      UUID employeeId,
      String temporaryPasswordHash,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now);

  /** The audit log of one employee or one role, newest first. */
  PageResult<AccessChange> history(UUID employeeOrRoleId, PageQuery page);

  /**
   * Customers who can sign in, by name.
   *
   * @param search part of a name, part of a phone number however it is written, or a whole customer
   *     profile id; empty for everyone
   */
  PageResult<CustomerCard> customers(Optional<String> search, PageQuery page);
}
