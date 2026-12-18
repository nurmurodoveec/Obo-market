package uz.obo.platform.identity.domain.customer;

import java.util.UUID;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * Who a customer is, as the administrator keeps it: the name the shop knows them by and the phone
 * number they sign in with.
 *
 * @param customerId the profile's id, which orders and prices refer to
 * @param userId the account the customer signs in with
 * @param version goes up by one with every change; sent back with the next one
 */
public record CustomerProfile(
    UUID customerId, UUID userId, String displayName, PhoneNumber phone, int version) {

  /**
   * Checks that this profile may be changed to a name and a phone number by someone who last saw it
   * at {@code expectedVersion}.
   *
   * @param credentialVersion the version of the account's credentials; a new phone number is a new
   *     credential and needs room for one more
   * @return whether the phone number changes, which signs the customer out everywhere
   * @throws ApplicationException {@code CUSTOMER_PROFILE_STALE} when the profile has changed since;
   *     {@code CUSTOMER_PROFILE_UNCHANGED} when there is nothing to change; {@code
   *     CUSTOMER_PROFILE_LIMIT} or {@code CUSTOMER_CREDENTIAL_LIMIT} when a version cannot go up
   *     any more
   */
  public boolean requireChange(
      int expectedVersion, String newDisplayName, PhoneNumber newPhone, int credentialVersion) {
    if (version != expectedVersion) {
      throw new ApplicationException(ErrorCode.CUSTOMER_PROFILE_STALE);
    }
    boolean phoneChanges = !phone.equals(newPhone);
    if (!phoneChanges && displayName.equals(newDisplayName)) {
      throw new ApplicationException(ErrorCode.CUSTOMER_PROFILE_UNCHANGED);
    }
    if (version == Integer.MAX_VALUE) {
      throw new ApplicationException(ErrorCode.CUSTOMER_PROFILE_LIMIT);
    }
    if (phoneChanges && credentialVersion == Integer.MAX_VALUE) {
      throw new ApplicationException(ErrorCode.CUSTOMER_CREDENTIAL_LIMIT);
    }
    return phoneChanges;
  }
}
