package uz.obo.platform.identity.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * The secret values of a session: 32 random bytes written as 43 URL-safe characters. The browser
 * holds the session token in a cookie; the database stores only its SHA-256, so a leaked database
 * does not let anyone sign in.
 */
public final class SessionToken {

  private static final Pattern FORM = Pattern.compile("[A-Za-z0-9_-]{43}");

  private SessionToken() {}

  public static String generate(SecureRandom random) {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  public static boolean isWellFormed(String token) {
    return token != null && FORM.matcher(token).matches();
  }

  /** Lower-case hex SHA-256 of {@code value}: how tokens and rate-limit keys are stored. */
  public static String sha256(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** Compares without revealing, through timing, where two values first differ. */
  public static boolean matches(String expected, String supplied) {
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
  }
}
