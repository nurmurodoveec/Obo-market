package uz.obo.platform.identity.domain.customer;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;

/** The customers' profiles, as the administrator reads and corrects them. */
public interface CustomerProfiles {

  /**
   * @param customerId a profile's id
   * @return nothing when there is no such profile
   */
  Optional<CustomerProfile> find(UUID customerId);

  /**
   * Changes a customer's name, phone number or both, inside the caller's transaction, and records
   * who did it and why. The account is locked first and the profile after it, the order every
   * change to an account takes. A new phone number is a new credential: it ends every session of
   * the customer. Orders already placed keep the contact they were placed with.
   *
   * @param expectedVersion the version of the profile the administrator was looking at
   * @throws ApplicationException {@code NOT_FOUND}; otherwise as {@link
   *     CustomerProfile#requireChange}
   * @throws org.springframework.dao.DuplicateKeyException when another account has the phone number
   */
  CustomerProfile change(
      UUID customerId,
      String displayName,
      PhoneNumber phone,
      int expectedVersion,
      String reason,
      UUID administratorId,
      Instant now);
}
