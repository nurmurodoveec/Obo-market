package uz.obo.platform.common.text;

import java.util.regex.Pattern;

/** Trimming text the way the API the platform replaces does. */
public final class Whitespace {

  // Java's strip() plus no-break spaces and the byte-order mark.
  private static final Pattern OUTER =
      Pattern.compile(
          "^[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+"
              + "|[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+$");

  private Whitespace() {}

  /** {@code text} without the space around it; the space inside it stays. */
  public static String trim(String text) {
    return OUTER.matcher(text).replaceAll("");
  }
}
