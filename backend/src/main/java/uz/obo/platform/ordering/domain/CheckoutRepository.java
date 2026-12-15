package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.Optional;

public interface CheckoutRepository {

  Optional<CheckoutContext> findContext(String tokenHash);

  void createContext(CheckoutContext context);

  /**
   * Inside the caller's transaction: the context, kept from being removed until the transaction
   * ends.
   */
  Optional<CheckoutContext> lockContext(String tokenHash);

  /**
   * Records a quote the buyer may turn into an order. Quotes are never changed afterwards.
   *
   * @param requestJson the normalized cart and fulfillment
   * @param snapshotJson the priced quote exactly as the buyer was shown it
   */
  void saveQuote(
      String tokenHash,
      Buyer buyer,
      String requestJson,
      String snapshotJson,
      Instant now,
      Instant expiresAt);
}
