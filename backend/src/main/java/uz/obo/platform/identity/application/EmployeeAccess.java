package uz.obo.platform.identity.application;

import uz.obo.platform.identity.domain.staff.Employee;

/**
 * An employee together with the temporary password just set for them. The password exists in
 * readable form only here, once: the administrator passes it on, and the database keeps its hash.
 */
public record EmployeeAccess(Employee employee, String temporaryPassword) {

  /** Keeps the password out of logs and error messages. */
  @Override
  public String toString() {
    return "EmployeeAccess[employee=" + employee.id() + "]";
  }
}
