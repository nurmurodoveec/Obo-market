package uz.obo.platform.common.text;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Ids as they are written: only the standard 36-character form of a UUID. */
public final class StandardUuid {

  private static final Pattern FORM =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"
              + "|00000000-0000-0000-0000-000000000000"
              + "|ffffffff-ffff-ffff-ffff-ffffffffffff");

  private StandardUuid() {}

  /** The id {@code text} spells; empty for anything else, where {@link UUID#fromString} guesses. */
  public static Optional<UUID> parse(String text) {
    if (text == null || !FORM.matcher(text).matches()) {
      return Optional.empty();
    }
    return Optional.of(UUID.fromString(text));
  }
}
