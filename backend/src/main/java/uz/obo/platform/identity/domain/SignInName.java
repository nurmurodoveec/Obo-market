package uz.obo.platform.identity.domain;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;

/**
 * What a person typed to say who they are, in the form accounts are stored under: a phone number
 * for a customer, a lower-case login name for staff.
 *
 * @param value the stored form when {@code wellFormed}; otherwise the cleaned-up input, kept only
 *     so that repeated attempts with the same wrong name are counted together
 * @param wellFormed {@code false} when no account can have this name
 */
public record SignInName(String value, boolean wellFormed) {

  private static final Pattern LOGIN = Pattern.compile("[a-z0-9][a-z0-9._-]{2,79}");

  public static SignInName of(Role role, String typed) {
    String cleaned = typed.strip().toLowerCase(Locale.ROOT);
    if (role != Role.CUSTOMER) {
      return new SignInName(cleaned, LOGIN.matcher(cleaned).matches());
    }
    try {
      return new SignInName(PhoneNumber.parse(typed).value(), true);
    } catch (ApplicationException notAPhoneNumber) {
      return new SignInName(cleaned, false);
    }
  }

  /** The name to look an account up by, when there can be one. */
  public Optional<String> lookupValue() {
    return wellFormed ? Optional.of(value) : Optional.empty();
  }
}
