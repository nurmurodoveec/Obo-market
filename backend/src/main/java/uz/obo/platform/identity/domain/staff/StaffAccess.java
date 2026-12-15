package uz.obo.platform.identity.domain.staff;

import java.util.List;
import java.util.UUID;

/**
 * What a member of staff may do right now.
 *
 * @param headAdministrator the administrator may do everything, with or without roles
 * @param employeeId the staff profile; {@code null} for the administrator
 * @param permissions in the order of their codes
 */
public record StaffAccess(
    boolean headAdministrator, UUID employeeId, List<Permission> permissions) {

  public StaffAccess {
    permissions = List.copyOf(permissions);
  }

  public static StaffAccess ofAdministrator() {
    return new StaffAccess(true, null, List.of(Permission.values()));
  }

  public boolean allows(Permission permission) {
    return headAdministrator || permissions.contains(permission);
  }
}
