package uz.obo.platform.identity.api;

import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

record PasswordChangeRequest(String currentPassword, String newPassword) {

  PasswordChangeRequest {
    if (!RegistrationRequest.isPasswordInput(currentPassword)
        || !RegistrationRequest.isPasswordInput(newPassword)) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }
}
