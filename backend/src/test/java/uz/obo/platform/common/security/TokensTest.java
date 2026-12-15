package uz.obo.platform.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

class TokensTest {

  @Test
  void aTokenIsFortyThreeUrlSafeCharactersAndNeverRepeats() {
    SecureRandom random = new SecureRandom();
    String first = Tokens.generate(random);
    String second = Tokens.generate(random);

    assertThat(first).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(second);
    assertThat(Tokens.isWellFormed(first)).isTrue();
  }

  @Test
  void recognisesMalformedTokens() {
    assertThat(Tokens.isWellFormed(null)).isFalse();
    assertThat(Tokens.isWellFormed("")).isFalse();
    assertThat(Tokens.isWellFormed("a".repeat(42))).isFalse();
    assertThat(Tokens.isWellFormed("a".repeat(44))).isFalse();
    assertThat(Tokens.isWellFormed("a".repeat(42) + "=")).isFalse();
  }

  @Test
  void hashesAsLowerCaseHexSha256() {
    assertThat(Tokens.sha256("abc"))
        .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
  }

  @Test
  void comparesWholeValues() {
    assertThat(Tokens.matches("abc", "abc")).isTrue();
    assertThat(Tokens.matches("abc", "abd")).isFalse();
    assertThat(Tokens.matches("abc", "ab")).isFalse();
  }
}
