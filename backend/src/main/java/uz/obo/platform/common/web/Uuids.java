package uz.obo.platform.common.web;

import java.util.UUID;
import java.util.regex.Pattern;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

public final class Uuids {

  private static final Pattern FORM =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"
              + "|00000000-0000-0000-0000-000000000000"
              + "|ffffffff-ffff-ffff-ffff-ffffffffffff");

  private Uuids() {}

  /**
   * Reads an id from a request. Only the standard 36-character form is accepted; anything else is
   * an {@code INVALID_REQUEST}, where {@link UUID#fromString} would guess.
   */
  public static UUID parse(String value) {
    if (value == null || !FORM.matcher(value).matches()) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    return UUID.fromString(value);
  }
}
