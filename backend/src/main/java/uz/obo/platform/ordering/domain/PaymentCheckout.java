package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A checkout that waits for the customer to pay by the payment QR. It holds the quote exactly as
 * the customer confirmed it; finishing the step turns that quote into the order with the same id
 * and number.
 *
 * @param assetId the payment QR image the customer was shown
 * @param snapshotJson the confirmed quote
 * @param finalizedAt when the order was created; {@code null} until then
 */
public record PaymentCheckout(
    UUID id,
    String number,
    String quoteHash,
    UUID assetId,
    String snapshotJson,
    Instant createdAt,
    Instant expiresAt,
    Instant finalizedAt) {

  public enum Status {
    PENDING,
    EXPIRED,
    FINALIZED
  }

  /** Finished wins over expired: an order that exists stays visible after the deadline. */
  public Status statusAt(Instant now) {
    if (finalizedAt != null) {
      return Status.FINALIZED;
    }
    return expiresAt.isAfter(now) ? Status.PENDING : Status.EXPIRED;
  }
}
