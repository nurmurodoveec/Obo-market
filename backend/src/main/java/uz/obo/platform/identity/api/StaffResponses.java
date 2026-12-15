package uz.obo.platform.identity.api;

import com.fasterxml.jackson.annotation.JsonRawValue;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import uz.obo.platform.identity.application.EmployeeAccess;
import uz.obo.platform.identity.domain.staff.AccessChange;
import uz.obo.platform.identity.domain.staff.CustomerCard;
import uz.obo.platform.identity.domain.staff.Employee;
import uz.obo.platform.identity.domain.staff.Permission;
import uz.obo.platform.identity.domain.staff.StaffAccess;
import uz.obo.platform.identity.domain.staff.StaffRole;

/** What the staff endpoints answer with. Contract: {@code api/openapi/identity.yaml}. */
final class StaffResponses {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private StaffResponses() {}

  /**
   * @param permissions by their codes, for example {@code orders.pick}
   */
  record Access(boolean headAdministrator, UUID employeeId, List<String> permissions) {
    static Access of(StaffAccess access) {
      return new Access(
          access.headAdministrator(), access.employeeId(), codes(access.permissions()));
    }
  }

  record Role(UUID id, String name, boolean active, int version, List<String> permissions) {
    static Role of(StaffRole role) {
      return new Role(
          role.id(), role.name(), role.active(), role.version(), codes(role.permissions()));
    }
  }

  record EmployeeItem(
      UUID id,
      UUID userId,
      String displayName,
      String login,
      boolean enabled,
      boolean mustChangePassword,
      int version,
      List<StaffRole.Reference> roles) {
    static EmployeeItem of(Employee employee) {
      return new EmployeeItem(
          employee.id(),
          employee.userId(),
          employee.displayName(),
          employee.login(),
          employee.enabled(),
          employee.mustChangePassword(),
          employee.version(),
          employee.roles());
    }
  }

  /**
   * @param temporaryPassword shown this once; the administrator passes it on to the employee
   */
  record EmployeeWithPassword(EmployeeItem item, String temporaryPassword) {
    static EmployeeWithPassword of(EmployeeAccess access) {
      return new EmployeeWithPassword(
          EmployeeItem.of(access.employee()), access.temporaryPassword());
    }
  }

  /**
   * @param before the recorded state before the change, as it was stored; {@code null} for
   *     something new
   * @param after the recorded state after the change, as it was stored
   */
  record Change(
      UUID id,
      UUID actorId,
      String action,
      String entityType,
      String entityId,
      String reason,
      @JsonRawValue String before,
      @JsonRawValue String after,
      String createdAt) {
    static Change of(AccessChange change) {
      return new Change(
          change.id(),
          change.actorId(),
          change.action(),
          change.entityType(),
          change.entityId(),
          change.reason(),
          change.beforeJson(),
          change.afterJson(),
          TIMESTAMP.format(change.createdAt()));
    }
  }

  /**
   * @param type {@code PERMANENT} for a customer who buys at wholesale prices, {@code RETAIL}
   *     otherwise
   */
  record Customer(UUID id, String displayName, String phone, String type) {
    static Customer of(CustomerCard card) {
      return new Customer(
          card.id(), card.displayName(), card.phone(), card.wholesale() ? "PERMANENT" : "RETAIL");
    }
  }

  private static List<String> codes(List<Permission> permissions) {
    return permissions.stream().map(Permission::code).toList();
  }
}
