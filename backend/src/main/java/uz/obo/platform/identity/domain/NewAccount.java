package uz.obo.platform.identity.domain;

import uz.obo.platform.common.contact.PhoneNumber;

/**
 * An account an administrator creates for someone else. It starts enabled, with a temporary
 * password its owner must replace at first sign-in.
 *
 * @param login the sign-in name of an employee; {@code null} for a customer
 * @param phone the sign-in name of a customer; {@code null} for an employee
 */
public record NewAccount(
    Role role, String displayName, String login, PhoneNumber phone, String passwordHash) {

  public NewAccount {
    boolean valid =
        displayName != null
            && !displayName.isBlank()
            && passwordHash != null
            && (role == Role.EMPLOYEE && login != null && phone == null
                || role == Role.CUSTOMER && phone != null && login == null);
    if (!valid) {
      throw new IllegalArgumentException("an employee has a login, a customer has a phone number");
    }
  }

  public static NewAccount employee(String displayName, String login, String passwordHash) {
    return new NewAccount(Role.EMPLOYEE, displayName, login, null, passwordHash);
  }

  public static NewAccount customer(String displayName, PhoneNumber phone, String passwordHash) {
    return new NewAccount(Role.CUSTOMER, displayName, null, phone, passwordHash);
  }
}
