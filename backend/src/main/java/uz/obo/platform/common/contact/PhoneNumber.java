package uz.obo.platform.common.contact;

import java.util.regex.Pattern;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * An Uzbekistan phone number in its one stored form, {@code +998} and nine digits. It is a
 * customer's sign-in name and an order's contact, so every way of writing the same number must give
 * the same value.
 */
public record PhoneNumber(String value) {

  private static final int MAX_INPUT_LENGTH = 64;
  private static final Pattern ALLOWED = Pattern.compile("[+0-9 ().\\-\\u00a0]+");
  private static final Pattern SEPARATORS = Pattern.compile("[ ().\\-\\u00a0]");
  private static final Pattern STORED_FORM = Pattern.compile("\\+998[0-9]{9}");
  private static final Pattern NATIONAL = Pattern.compile("[0-9]{9}");

  public PhoneNumber {
    if (value == null || !STORED_FORM.matcher(value).matches()) {
      throw new ApplicationException(ErrorCode.INVALID_PHONE);
    }
  }

  /**
   * Reads a number as people write it: nine national digits, or with 998 or +998 in front, with
   * spaces, dots, dashes and brackets anywhere. Which operator a prefix belongs to is not checked.
   */
  public static PhoneNumber parse(String input) {
    if (input == null || input.length() > MAX_INPUT_LENGTH) {
      throw new ApplicationException(ErrorCode.INVALID_PHONE);
    }
    String trimmed = input.strip();
    if (!ALLOWED.matcher(trimmed).matches()) {
      throw new ApplicationException(ErrorCode.INVALID_PHONE);
    }
    String digits = SEPARATORS.matcher(trimmed).replaceAll("");
    if (digits.startsWith("+998")) {
      digits = digits.substring(4);
    } else if (digits.length() == 12 && digits.startsWith("998")) {
      digits = digits.substring(3);
    }
    if (!NATIONAL.matcher(digits).matches()) {
      throw new ApplicationException(ErrorCode.INVALID_PHONE);
    }
    return new PhoneNumber("+998" + digits);
  }
}
