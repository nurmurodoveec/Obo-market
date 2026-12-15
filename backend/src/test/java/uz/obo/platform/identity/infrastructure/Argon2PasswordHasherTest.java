package uz.obo.platform.identity.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class Argon2PasswordHasherTest {

  // Produced by the system being replaced (node-argon2 0.45) for these exact passwords.
  private static final String ASCII_PASSWORD = "Correct-Horse-7-Battery";
  private static final String ASCII_HASH =
      "$argon2id$v=19$m=65536,p=1,t=3$MDEyMzQ1Njc4OWFiY2RlZg"
          + "$lR49/ZNlNzsREsnm2/G3AcNIS2qckLD7auWsepm6x/8";
  private static final String UNICODE_PASSWORD = "Ўзбек пароли 🔐 12345";
  private static final String UNICODE_HASH =
      "$argon2id$v=19$m=65536,p=1,t=3$ZmVkY2JhOTg3NjU0MzIxMA"
          + "$NoQvOfKFSq78WSBkMA3AR6Z1YTN/hI3mUc7rOX0H8Ew";

  private final Argon2PasswordHasher hasher = new Argon2PasswordHasher();

  @Test
  void verifiesHashesMadeByTheSystemBeingReplaced() {
    assertThat(hasher.verify(ASCII_HASH, ASCII_PASSWORD)).isTrue();
    assertThat(hasher.verify(UNICODE_HASH, UNICODE_PASSWORD)).isTrue();
  }

  @Test
  void rejectsAWrongPassword() {
    assertThat(hasher.verify(ASCII_HASH, ASCII_PASSWORD + " ")).isFalse();
    assertThat(hasher.verify(ASCII_HASH, ASCII_PASSWORD.toLowerCase())).isFalse();
  }

  @Test
  void acceptsTheParametersInEitherOrder() {
    String referenceOrder = ASCII_HASH.replace("m=65536,p=1,t=3", "m=65536,t=3,p=1");

    assertThat(hasher.verify(referenceOrder, ASCII_PASSWORD)).isTrue();
  }

  @Test
  void verifiesItsOwnHashesAndSaltsEachOne() {
    String first = hasher.hash(ASCII_PASSWORD);
    String second = hasher.hash(ASCII_PASSWORD);

    assertThat(first)
        .matches("\\$argon2id\\$v=19\\$m=65536,t=3,p=1\\$[A-Za-z0-9+/]{22}\\$[A-Za-z0-9+/]{43}")
        .isNotEqualTo(second);
    assertThat(hasher.verify(first, ASCII_PASSWORD)).isTrue();
  }

  @Test
  void refusesHashesWithAnyOtherAlgorithmOrCost() {
    String cheaper = ASCII_HASH.replace("m=65536", "m=8");
    String costlier = ASCII_HASH.replace("t=3", "t=300");
    String otherAlgorithm = ASCII_HASH.replace("argon2id", "argon2i");

    for (String refused :
        new String[] {cheaper, costlier, otherAlgorithm, "", "plain-text", "$2b$10$abcdefgh"}) {
      assertThat(hasher.verify(refused, ASCII_PASSWORD)).isFalse();
    }
    assertThat(hasher.verify(null, ASCII_PASSWORD)).isFalse();
  }
}
