package uz.obo.platform.identity.domain.staff;

import java.util.List;
import java.util.UUID;

/**
 * An employee as the administrator manages them.
 *
 * @param id the staff profile
 * @param userId the account the employee signs in with
 * @param version grows with every change to the profile, the roles or the access; a change must
 *     name the version it was decided on
 * @param roles in the order of their names
 */
public record Employee(
    UUID id,
    UUID userId,
    String displayName,
    String login,
    boolean enabled,
    boolean mustChangePassword,
    int version,
    List<StaffRole.Reference> roles) {

  public Employee {
    roles = List.copyOf(roles);
  }

  public List<UUID> roleIds() {
    return roles.stream().map(StaffRole.Reference::id).toList();
  }
}
