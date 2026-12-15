package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A quote as it was stored when the buyer was shown it.
 *
 * @param requestJson the normalized cart and fulfillment
 * @param snapshotJson the priced quote
 */
public record StoredQuote(
    UUID actorUserId,
    String actorSessionHash,
    Integer credentialVersion,
    String guestContextHash,
    String requestJson,
    String snapshotJson,
    Instant createdAt,
    Instant expiresAt) {

  /** A quote can be submitted only by the very buyer, session and credentials it was made for. */
  public boolean belongsTo(Buyer buyer) {
    return switch (buyer) {
      case Buyer.Guest guest -> guest.contextHash().equals(guestContextHash) && actorUserId == null;
      case Buyer.Customer customer ->
          customer.userId().equals(actorUserId)
              && customer.sessionHash().equals(actorSessionHash)
              && credentialVersion != null
              && customer.credentialVersion() == credentialVersion
              && guestContextHash == null;
    };
  }

  public boolean isLiveAt(Instant now) {
    return !createdAt.isAfter(now) && expiresAt.isAfter(now);
  }
}
