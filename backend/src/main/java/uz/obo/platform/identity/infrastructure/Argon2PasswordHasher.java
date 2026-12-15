package uz.obo.platform.identity.infrastructure;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Pattern;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.springframework.stereotype.Component;
import uz.obo.platform.identity.domain.PasswordHasher;

/**
 * Argon2id with exactly one set of parameters: 64 MiB of memory, 3 passes, 1 lane, a 16-byte salt
 * and a 32-byte hash, the same as the system being replaced, so each verifies the other's hashes. A
 * stored hash with any other parameters is refused: the cost of a verification must never be
 * decided by what is in the database.
 */
@Component
class Argon2PasswordHasher implements PasswordHasher {

  private static final int MEMORY_KIB = 65_536;
  private static final int PASSES = 3;
  private static final int LANES = 1;
  private static final int SALT_BYTES = 16;
  private static final int HASH_BYTES = 32;
  private static final String PARAMETERS = "m=65536,p=1,t=3";
  private static final Pattern SALT_FORM = Pattern.compile("[A-Za-z0-9+/]{22}");
  private static final Pattern HASH_FORM = Pattern.compile("[A-Za-z0-9+/]{43}");

  private final SecureRandom random = new SecureRandom();
  private final byte[] decoySalt = randomSalt();

  @Override
  public String hash(String password) {
    byte[] salt = randomSalt();
    Base64.Encoder base64 = Base64.getEncoder().withoutPadding();
    return "$argon2id$v=19$m=65536,t=3,p=1$"
        + base64.encodeToString(salt)
        + "$"
        + base64.encodeToString(compute(password, salt));
  }

  @Override
  public boolean verify(String encodedHash, String password) {
    String[] parts = encodedHash == null ? new String[0] : encodedHash.split("\\$", -1);
    boolean accepted =
        parts.length == 6
            && parts[0].isEmpty()
            && parts[1].equals("argon2id")
            && parts[2].equals("v=19")
            && sorted(parts[3]).equals(PARAMETERS)
            && SALT_FORM.matcher(parts[4]).matches()
            && HASH_FORM.matcher(parts[5]).matches();
    if (!accepted) {
      verifyNothing(password);
      return false;
    }
    byte[] expected = Base64.getDecoder().decode(parts[5]);
    byte[] actual = compute(password, Base64.getDecoder().decode(parts[4]));
    return MessageDigest.isEqual(expected, actual);
  }

  @Override
  public void verifyNothing(String password) {
    compute(password, decoySalt);
  }

  private static byte[] compute(String password, byte[] salt) {
    Argon2BytesGenerator generator = new Argon2BytesGenerator();
    generator.init(
        new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(MEMORY_KIB)
            .withIterations(PASSES)
            .withParallelism(LANES)
            .withSalt(salt)
            .build());
    byte[] hash = new byte[HASH_BYTES];
    // No normalisation or truncation: the password's exact UTF-8 bytes are hashed.
    generator.generateBytes(password.getBytes(StandardCharsets.UTF_8), hash);
    return hash;
  }

  /** Libraries write the three parameters in different orders. */
  private static String sorted(String parameters) {
    String[] each = parameters.split(",");
    Arrays.sort(each);
    return String.join(",", each);
  }

  private byte[] randomSalt() {
    byte[] salt = new byte[SALT_BYTES];
    random.nextBytes(salt);
    return salt;
  }
}
