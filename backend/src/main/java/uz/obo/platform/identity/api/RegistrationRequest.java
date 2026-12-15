package uz.obo.platform.identity.api;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * @param phone as the customer wrote it; whether it is a phone number is decided after the attempt
 *     has been counted
 * @param password whether it is acceptable is answered with its own error codes, not here
 */
record RegistrationRequest(String displayName, String phone, String password) {

  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");

  RegistrationRequest {
    boolean valid =
        displayName != null
            && !displayName.isBlank()
            && displayName.strip().length() <= 160
            && !CONTROL_CHARACTER.matcher(displayName.strip()).find()
            && phone != null
            && !phone.isBlank()
            && phone.strip().length() <= 64
            && isPasswordInput(password);
    if (!valid) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }

  /** What any password field may carry at all: something, and not an unbounded amount of it. */
  static boolean isPasswordInput(String password) {
    return password != null
        && !password.isEmpty()
        && password.codePointCount(0, password.length()) <= 128
        && password.getBytes(StandardCharsets.UTF_8).length <= 256;
  }
}
