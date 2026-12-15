package uz.obo.platform.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uz.obo.platform.common.error.ErrorCode;

/** The examples come from the tests of the system being replaced. */
class PhoneNumberTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "+998901234567",
        "998901234567",
        "901234567",
        "+998 (90) 123-45-67",
        "(90) 123 45 67",
        "  +998 90.123.45.67  ",
        "+998 90 123 45 67"
      })
  void everyWayOfWritingANumberGivesTheSameStoredForm(String written) {
    assertThat(PhoneNumber.parse(written).value()).isEqualTo("+998901234567");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "+79991234567",
        "+19991234567",
        "00998901234567",
        "+99890123456",
        "+9989012345678",
        "+998901234567 ext 1",
        "90/123/45/67",
        "++998901234567",
        "+998９０１２３４５６７",
        "90\n1234567",
        "9012345678901234567890123456789012345678901234567890123456789012345"
      })
  void anythingElseIsNotAPhoneNumber(String written) {
    assertFailsWith(ErrorCode.INVALID_PHONE, () -> PhoneNumber.parse(written));
  }

  @Test
  void theStoredFormItselfIsChecked() {
    assertFailsWith(ErrorCode.INVALID_PHONE, () -> new PhoneNumber("901234567"));
    assertFailsWith(ErrorCode.INVALID_PHONE, () -> new PhoneNumber(null));
  }
}
