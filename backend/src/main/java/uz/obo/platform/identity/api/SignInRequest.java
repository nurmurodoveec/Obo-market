package uz.obo.platform.identity.api;

import java.nio.charset.StandardCharsets;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.domain.Role;

/**
 * @param identifier a phone number for a customer, a login name for staff
 */
record SignInRequest(Role role, String identifier, String password) {

  private static final int MAX_IDENTIFIER_LENGTH = 160;
  private static final int MAX_PASSWORD_CHARACTERS = 128;
  private static final int MAX_PASSWORD_BYTES = 256;

  /** Rejects what cannot be a sign-in before any work is spent on it. */
  SignInRequest {
    boolean valid =
        role != null
            && identifier != null
            && !identifier.isBlank()
            && identifier.strip().length() <= MAX_IDENTIFIER_LENGTH
            && password != null
            && !password.isEmpty()
            && password.codePointCount(0, password.length()) <= MAX_PASSWORD_CHARACTERS
            && password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES;
    if (!valid) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }
}
