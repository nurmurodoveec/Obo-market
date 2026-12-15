package uz.obo.platform.identity.domain;

import java.util.UUID;

/**
 * Someone who can sign in.
 *
 * @param login staff sign-in name; {@code null} for customers
 * @param phone customer sign-in name; may also be set for staff
 * @param passwordHash {@code null} until a password has been set
 * @param credentialVersion grows whenever the password or access changes; sessions made under an
 *     older version stop working
 * @param employeeId the staff profile, for employees
 * @param customerId the customer profile, for customers
 * @param wholesaleApproved whether an administrator granted this customer wholesale prices
 */
public record Account(
    UUID id,
    Role role,
    String login,
    String phone,
    String passwordHash,
    boolean enabled,
    boolean mustChangePassword,
    int credentialVersion,
    UUID employeeId,
    UUID customerId,
    String displayName,
    boolean wholesaleApproved) {

  public boolean canSignIn() {
    return enabled && passwordHash != null;
  }
}
