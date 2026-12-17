package uz.obo.platform.common.web;

import java.util.UUID;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.text.StandardUuid;

public final class Uuids {

  private Uuids() {}

  /**
   * Reads an id from a request. Only the standard 36-character form is accepted; anything else is
   * an {@code INVALID_REQUEST}, where {@link UUID#fromString} would guess.
   */
  public static UUID parse(String value) {
    return StandardUuid.parse(value)
        .orElseThrow(() -> new ApplicationException(ErrorCode.INVALID_REQUEST));
  }
}
