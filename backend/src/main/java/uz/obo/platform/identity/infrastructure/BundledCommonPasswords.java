package uz.obo.platform.identity.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.stereotype.Component;
import uz.obo.platform.identity.domain.CommonPasswords;

/**
 * The 100 000 most used passwords published by the UK National Cyber Security Centre (the file
 * {@code 100k-most-used-passwords-NCSC.txt} of the SecLists project), bundled so the check never
 * leaves the server.
 *
 * <p>{@code identity/common-passwords.bin} holds, for every entry of at least six characters, the
 * first eight bytes of the SHA-256 of its lower-case form, sorted as unsigned bytes: 92 067 keys.
 * It is the same file, byte for byte, that the system being replaced uses. To rebuild it, apply
 * that recipe to the list; the test checks the result's SHA-256.
 */
@Component
class BundledCommonPasswords implements CommonPasswords {

  private static final String RESOURCE = "/identity/common-passwords.bin";
  private static final int KEY_BYTES = 8;

  private final byte[] keys;

  BundledCommonPasswords() {
    try (InputStream resource = BundledCommonPasswords.class.getResourceAsStream(RESOURCE)) {
      if (resource == null) {
        throw new IllegalStateException(RESOURCE + " is missing");
      }
      keys = resource.readAllBytes();
    } catch (IOException unreadable) {
      throw new IllegalStateException(RESOURCE + " cannot be read", unreadable);
    }
    if (keys.length == 0 || keys.length % KEY_BYTES != 0) {
      throw new IllegalStateException(RESOURCE + " is not a list of 8-byte keys");
    }
  }

  @Override
  public boolean contains(String password) {
    byte[] key = Arrays.copyOf(sha256(password.toLowerCase(Locale.ROOT)), KEY_BYTES);
    int low = 0;
    int high = keys.length / KEY_BYTES;
    while (low < high) {
      int middle = (low + high) >>> 1;
      int from = middle * KEY_BYTES;
      int order = Arrays.compareUnsigned(keys, from, from + KEY_BYTES, key, 0, KEY_BYTES);
      if (order == 0) {
        return true;
      }
      if (order < 0) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return false;
  }

  /** The bundled file, for the test that pins its content. */
  byte[] keys() {
    return keys.clone();
  }

  private static byte[] sha256(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
