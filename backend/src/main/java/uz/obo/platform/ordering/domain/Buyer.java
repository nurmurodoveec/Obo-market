package uz.obo.platform.ordering.domain;

import java.util.Optional;
import java.util.UUID;

/** Who is checking out: a guest known only by a checkout context, or a signed-in customer. */
public sealed interface Buyer {

  /**
   * @param contextHash SHA-256 of the guest's checkout context token
   */
  record Guest(String contextHash) implements Buyer {}

  /**
   * @param sessionHash SHA-256 of the session token the customer is signed in with
   * @param credentialVersion the account's credential version at checkout
   * @param wholesaleApproved whether the customer buys at wholesale prices
   */
  record Customer(
      UUID userId,
      UUID customerId,
      String sessionHash,
      int credentialVersion,
      boolean wholesaleApproved)
      implements Buyer {}

  /** The customer whose wholesale and personal prices apply; empty means retail prices. */
  default Optional<UUID> wholesaleCustomerId() {
    return this instanceof Customer customer && customer.wholesaleApproved()
        ? Optional.of(customer.customerId())
        : Optional.empty();
  }
}
