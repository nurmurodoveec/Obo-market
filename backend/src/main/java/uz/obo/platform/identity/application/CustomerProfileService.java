package uz.obo.platform.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.domain.customer.CustomerProfile;
import uz.obo.platform.identity.domain.customer.CustomerProfiles;

/**
 * A customer's profile, read and corrected by the administrator: the name the shop knows the
 * customer by and the phone number they sign in with.
 *
 * <p>Both run as one serializable transaction that first locks the administrator's own session, as
 * the system being replaced runs them. A transaction the database refuses because it collided with
 * another starts over; when every attempt collides the answer is {@code CUSTOMER_PROFILE_STALE},
 * the same answer as for a profile that has changed.
 */
@Service
public class CustomerProfileService {

  static final String NOT_FOUND = "The customer profile was not found";
  static final String BUSY = "Refresh the customer profile before saving";
  static final String PHONE_TAKEN = "The phone number is already assigned to an account";

  private final CustomerProfiles profiles;
  private final AuthService auth;
  private final SerializableTransactions transactions;
  private final Clock clock;

  CustomerProfileService(
      CustomerProfiles profiles,
      AuthService auth,
      SerializableTransactions transactions,
      Clock clock) {
    this.profiles = profiles;
    this.auth = auth;
    this.transactions = transactions;
    this.clock = clock;
  }

  /**
   * @param customerId the profile's id, not the account's
   * @throws ApplicationException {@code NOT_FOUND}
   */
  public CustomerProfile read(AuthenticatedSession administrator, UUID customerId) {
    return asAdministrator(
        administrator,
        actor ->
            profiles
                .find(customerId)
                .orElseThrow(() -> new ApplicationException(ErrorCode.NOT_FOUND, NOT_FOUND)));
  }

  /**
   * Changes the name, the phone number or both. A new phone number signs the customer out
   * everywhere: it is what they sign in with.
   *
   * @param expectedVersion the version of the profile the administrator was looking at
   * @param reason why, for the audit log
   * @throws ApplicationException {@code NOT_FOUND}; {@code CUSTOMER_PROFILE_STALE}; {@code
   *     CUSTOMER_PROFILE_UNCHANGED}; {@code CUSTOMER_PROFILE_LIMIT}; {@code
   *     CUSTOMER_CREDENTIAL_LIMIT}; {@code ACCOUNT_CONFLICT} when another account has the phone
   *     number
   */
  public CustomerProfile change(
      AuthenticatedSession administrator,
      UUID customerId,
      String displayName,
      PhoneNumber phone,
      int expectedVersion,
      String reason) {
    try {
      return asAdministrator(
          administrator,
          actor ->
              profiles.change(
                  customerId, displayName, phone, expectedVersion, reason, actor, now()));
    } catch (DuplicateKeyException taken) {
      throw new ApplicationException(ErrorCode.ACCOUNT_CONFLICT, PHONE_TAKEN);
    }
  }

  private CustomerProfile asAdministrator(
      AuthenticatedSession administrator, Function<UUID, CustomerProfile> work) {
    return transactions.run(
        () -> work.apply(auth.lockLiveAdministrator(administrator.tokenHash()).userId()),
        () -> new ApplicationException(ErrorCode.CUSTOMER_PROFILE_STALE, BUSY));
  }

  /** The database keeps milliseconds; anything finer would not survive a round trip. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
