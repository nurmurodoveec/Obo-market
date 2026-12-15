package uz.obo.platform.identity.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BundledCommonPasswordsTest {

  private final BundledCommonPasswords passwords = new BundledCommonPasswords();

  /** The same file, byte for byte, as the system being replaced uses. */
  @Test
  void theBundledListIsThePinnedOne() throws Exception {
    byte[] keys = passwords.keys();

    assertThat(keys.length / 8).isEqualTo(92_067);
    assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(keys)))
        .isEqualTo("a8bf5664e3401a7c939a0bb363677f1ebf180a93b0199a04739272ed0926c2b2");
  }

  @ParameterizedTest
  @ValueSource(strings = {"123456", "qwerty", "password", "PASSWORD", "Qwerty123", "iloveyou"})
  void knowsCommonPasswordsIgnoringCase(String password) {
    assertThat(passwords.contains(password)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"Correct-Horse-7-Battery", "samarqand-non-2026", "Ўзбек пароли 🔐 12345"})
  void doesNotKnowUncommonOnes(String password) {
    assertThat(passwords.contains(password)).isFalse();
  }
}
