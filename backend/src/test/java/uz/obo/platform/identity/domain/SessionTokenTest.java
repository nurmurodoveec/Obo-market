package uz.obo.platform.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

class SessionTokenTest {

  @Test
  void aTokenIsFortyThreeUrlSafeCharactersAndNeverRepeats() {
    SecureRandom random = new SecureRandom();
    String first = SessionToken.generate(random);
    String second = SessionToken.generate(random);

    assertThat(first).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(second);
    assertThat(SessionToken.isWellFormed(first)).isTrue();
  }

  @Test
  void recognisesMalformedTokens() {
    assertThat(SessionToken.isWellFormed(null)).isFalse();
    assertThat(SessionToken.isWellFormed("")).isFalse();
    assertThat(SessionToken.isWellFormed("a".repeat(42))).isFalse();
    assertThat(SessionToken.isWellFormed("a".repeat(44))).isFalse();
    assertThat(SessionToken.isWellFormed("a".repeat(42) + "=")).isFalse();
  }

  @Test
  void hashesAsLowerCaseHexSha256() {
    assertThat(SessionToken.sha256("abc"))
        .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
  }

  @Test
  void comparesWholeValues() {
    assertThat(SessionToken.matches("abc", "abc")).isTrue();
    assertThat(SessionToken.matches("abc", "abd")).isFalse();
    assertThat(SessionToken.matches("abc", "ab")).isFalse();
  }
}
