package uz.obo.platform.identity.domain.staff;

import java.util.List;
import java.util.UUID;

/**
 * A named set of permissions that employees can be given.
 *
 * @param active an inactive role grants nothing and cannot be newly assigned
 * @param version grows with every change; a change must name the version it was decided on
 * @param permissions in the order of their codes
 */
public record StaffRole(
    UUID id, String name, boolean active, int version, List<Permission> permissions) {

  public StaffRole {
    permissions = List.copyOf(permissions);
  }

  /** A role as an employee's record mentions it. */
  public record Reference(UUID id, String name, boolean active) {}
}
