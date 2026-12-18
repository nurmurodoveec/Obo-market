package uz.obo.platform.identity.domain.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

class CustomerProfileTest {

  private static final PhoneNumber PHONE = new PhoneNumber("+998901234567");
  private static final PhoneNumber OTHER_PHONE = new PhoneNumber("+998935550011");
  private static final int LAST = Integer.MAX_VALUE;

  @Test
  void aNewNameAloneKeepsThePhoneNumber() {
    assertThat(profile(4).requireChange(4, "Aziz Karimov do‘koni", PHONE, 1)).isFalse();
  }

  @Test
  void aNewPhoneNumberIsSaidToChangeWithOrWithoutANewName() {
    assertThat(profile(4).requireChange(4, "Aziz Karimov", OTHER_PHONE, 1)).isTrue();
    assertThat(profile(4).requireChange(4, "Aziz Karimov do‘koni", OTHER_PHONE, 1)).isTrue();
  }

  @Test
  void refusesAChangeMadeToAnotherVersion() {
    assertRefused(ErrorCode.CUSTOMER_PROFILE_STALE, profile(4), 3, "Yangi nom", PHONE, 1);
    assertRefused(ErrorCode.CUSTOMER_PROFILE_STALE, profile(4), 5, "Yangi nom", PHONE, 1);
  }

  @Test
  void refusesAChangeThatChangesNothing() {
    assertRefused(ErrorCode.CUSTOMER_PROFILE_UNCHANGED, profile(4), 4, "Aziz Karimov", PHONE, 1);
  }

  /** Names are compared as written: another case is another name. */
  @Test
  void takesANameThatDiffersOnlyInCaseAsAChange() {
    assertThat(profile(4).requireChange(4, "aziz karimov", PHONE, 1)).isFalse();
  }

  @Test
  void refusesAnyChangeOnceTheProfilesVersionCannotGoUp() {
    assertRefused(ErrorCode.CUSTOMER_PROFILE_LIMIT, profile(LAST), LAST, "Yangi nom", PHONE, 1);
    assertRefused(
        ErrorCode.CUSTOMER_PROFILE_LIMIT, profile(LAST), LAST, "Aziz Karimov", OTHER_PHONE, 1);
  }

  @Test
  void refusesANewPhoneNumberOnceTheCredentialVersionCannotGoUp() {
    assertRefused(
        ErrorCode.CUSTOMER_CREDENTIAL_LIMIT, profile(4), 4, "Aziz Karimov", OTHER_PHONE, LAST);
    // A new name is no new credential.
    assertThat(profile(4).requireChange(4, "Yangi nom", PHONE, LAST)).isFalse();
  }

  /** The first reason found is the one given, in the order the running system checks them. */
  @Test
  void saysTheFirstReasonOfSeveral() {
    assertRefused(ErrorCode.CUSTOMER_PROFILE_STALE, profile(LAST), 1, "Aziz Karimov", PHONE, LAST);
    assertRefused(
        ErrorCode.CUSTOMER_PROFILE_UNCHANGED, profile(LAST), LAST, "Aziz Karimov", PHONE, LAST);
    assertRefused(
        ErrorCode.CUSTOMER_PROFILE_LIMIT, profile(LAST), LAST, "Aziz Karimov", OTHER_PHONE, LAST);
  }

  private static void assertRefused(
      ErrorCode code,
      CustomerProfile profile,
      int expectedVersion,
      String name,
      PhoneNumber phone,
      int credentialVersion) {
    assertThatExceptionOfType(ApplicationException.class)
        .isThrownBy(() -> profile.requireChange(expectedVersion, name, phone, credentialVersion))
        .satisfies(refused -> assertThat(refused.code()).isEqualTo(code));
  }

  private static CustomerProfile profile(int version) {
    return new CustomerProfile(
        UUID.randomUUID(), UUID.randomUUID(), "Aziz Karimov", PHONE, version);
  }
}
