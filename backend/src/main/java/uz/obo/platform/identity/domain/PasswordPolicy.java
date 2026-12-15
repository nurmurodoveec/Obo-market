package uz.obo.platform.identity.domain;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import uz.obo.platform.common.contact.PhoneNumber;

/**
 * What a new password must look like. Length is the only rule about its content: no required
 * symbols or digits, any script allowed. Customers also may not use a common password or their own
 * phone number (see {@link CommonPasswords}).
 */
public final class PasswordPolicy {

  public static final int CUSTOMER_MIN_LENGTH = 6;
  public static final int STAFF_MIN_LENGTH = 12;
  public static final int MAX_LENGTH = 128;

  /** Bounds the work of hashing whatever script the password is written in. */
  public static final int MAX_BYTES = 256;

  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");
  private static final Pattern PHONE_PUNCTUATION = Pattern.compile("[\\s().+\\-]");

  private PasswordPolicy() {}

  /** Length is counted in characters as people see them, not in bytes or UTF-16 units. */
  public static boolean hasAcceptableLength(String password, int minimumLength) {
    int length = password.codePointCount(0, password.length());
    return length >= minimumLength
        && length <= MAX_LENGTH
        && password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES
        && !CONTROL_CHARACTER.matcher(password).find();
  }

  /**
   * Whether the password is just the account's phone number, with or without the country code and
   * however it is punctuated.
   */
  public static boolean isPhoneNumber(String password, PhoneNumber phone) {
    String national = phone.value().substring("+998".length());
    String candidate = PHONE_PUNCTUATION.matcher(password.strip()).replaceAll("");
    return candidate.equals(national) || candidate.equals("998" + national);
  }
}
