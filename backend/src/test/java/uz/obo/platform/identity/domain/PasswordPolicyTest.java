package uz.obo.platform.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uz.obo.platform.common.contact.PhoneNumber;

class PasswordPolicyTest {

  private static final PhoneNumber PHONE = new PhoneNumber("+998901234567");

  @Test
  void lengthIsCountedInCharactersWhateverTheScript() {
    assertThat(PasswordPolicy.hasAcceptableLength("abcde", 6)).isFalse();
    assertThat(PasswordPolicy.hasAcceptableLength("abcdef", 6)).isTrue();
    assertThat(PasswordPolicy.hasAcceptableLength("паролю", 6)).isTrue();
    assertThat(PasswordPolicy.hasAcceptableLength("🔐🔐🔐🔐🔐🔐", 6)).isTrue();
    assertThat(PasswordPolicy.hasAcceptableLength("🔐🔐🔐🔐🔐", 6)).isFalse();
    assertThat(PasswordPolicy.hasAcceptableLength("a".repeat(128), 12)).isTrue();
    assertThat(PasswordPolicy.hasAcceptableLength("a".repeat(129), 12)).isFalse();
  }

  @Test
  void aPasswordMayNotExceedTheByteLimitOrContainControlCharacters() {
    assertThat(PasswordPolicy.hasAcceptableLength("🔐".repeat(64), 6)).isTrue(); // 256 bytes
    assertThat(PasswordPolicy.hasAcceptableLength("🔐".repeat(65), 6)).isFalse();
    assertThat(PasswordPolicy.hasAcceptableLength("abc\tdef", 6)).isFalse();
    assertThat(PasswordPolicy.hasAcceptableLength("abc\u0000def", 6)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "901234567",
        "998901234567",
        "+998901234567",
        " +998 (90) 123-45-67 ",
        "90.123.45.67"
      })
  void recognisesTheAccountsOwnPhoneNumberHoweverItIsWritten(String password) {
    assertThat(PasswordPolicy.isPhoneNumber(password, PHONE)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"901234568", "9012345670", "x901234567", "tel901234567"})
  void anythingElseIsNotThePhoneNumber(String password) {
    assertThat(PasswordPolicy.isPhoneNumber(password, PHONE)).isFalse();
  }
}
