package uz.obo.platform.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SignInNameTest {

  @Test
  void aCustomerSignsInByPhoneHoweverItIsWritten() {
    assertThat(SignInName.of(Role.CUSTOMER, " (90) 123-45-67 ").lookupValue())
        .contains("+998901234567");
  }

  @Test
  void staffSignInByLoginNameIgnoringCaseAndSurroundingSpace() {
    assertThat(SignInName.of(Role.EMPLOYEE, "  Aziz.Karimov ").lookupValue())
        .contains("aziz.karimov");
    assertThat(SignInName.of(Role.ADMIN, "admin").lookupValue()).contains("admin");
  }

  @Test
  void aNameNoAccountCanHaveIsNotLookedUpButStillCounted() {
    SignInName notAPhone = SignInName.of(Role.CUSTOMER, " Aziz ");
    SignInName tooShort = SignInName.of(Role.EMPLOYEE, "ab");
    SignInName aPhoneForStaff = SignInName.of(Role.EMPLOYEE, "+998901234567");

    assertThat(notAPhone.lookupValue()).isEmpty();
    assertThat(notAPhone.value()).isEqualTo("aziz");
    assertThat(tooShort.lookupValue()).isEmpty();
    assertThat(aPhoneForStaff.lookupValue()).isEmpty();
  }
}
