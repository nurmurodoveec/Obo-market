package uz.obo.platform.identity.api;

import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.domain.Role;

/**
 * @param identifier a phone number for a customer, a login name for staff
 */
record SignInRequest(Role role, String identifier, String password) {

  private static final int MAX_IDENTIFIER_LENGTH = 160;

  /** Rejects what cannot be a sign-in before any work is spent on it. */
  SignInRequest {
    boolean valid =
        role != null
            && identifier != null
            && !identifier.isBlank()
            && identifier.strip().length() <= MAX_IDENTIFIER_LENGTH
            && RegistrationRequest.isPasswordInput(password);
    if (!valid) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }
}
