package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * Everything that turning a quote into an order reads and writes. Every method runs inside the
 * caller's transaction.
 */
public interface OrderRepository {

  /**
   * Makes every other transaction working on the same named thing wait until this one ends, even
   * before any row for it exists.
   */
  void lock(String name);

  /**
   * The remembered answer to a request that was already handled.
   *
   * @param responseCode 201 for an order, 202 for a payment step
   */
  record Remembered(String requestHash, boolean completed, int responseCode, String responseJson) {}

  Optional<Remembered> findRemembered(String scope, String key);

  void remember(
      String scope,
      String key,
      String requestHash,
      UUID actorId,
      int responseCode,
      String responseJson,
      Instant now);

  /** The quote, locked so it cannot be submitted twice at the same moment. */
  Optional<StoredQuote> lockQuote(String tokenHash);

  boolean orderExistsForQuote(String quoteHash);

  /** The payment step already opened for this quote, if any. */
  Optional<UUID> paymentCheckoutForQuote(UUID customerId, String quoteHash);

  /** The customer's newest payment step that is neither finished nor expired. */
  Optional<UUID> openPaymentCheckout(UUID customerId, Instant now);

  /** Whether the customer finished a payment step at or after {@code since}. */
  boolean paymentFinalizedSince(UUID customerId, Instant since);

  void createPaymentCheckout(
      UUID id,
      String number,
      UUID customerId,
      String quoteHash,
      UUID assetId,
      String quoteJson,
      Instant now,
      Instant expiresAt);

  /**
   * The customer's own payment step.
   *
   * @param forUpdate keeps it from being finished twice at the same moment
   */
  Optional<PaymentCheckout> findPaymentCheckout(UUID customerId, UUID id, boolean forUpdate);

  /** Records that the payment step became the order with the same id. */
  void finalizePaymentCheckout(UUID id, Instant now);

  /** An order as its buyer is told about it. */
  Optional<OrderReceipt> findOrder(UUID id);

  /** One line of a new order, with what the product was at that moment. */
  record NewOrderItem(
      UUID productId,
      String sku,
      String nameRu,
      String nameUz,
      PackType packType,
      int piecesPerBox,
      Integer blocksPerBox,
      Integer piecesPerBlock,
      SaleUnit unit,
      int quantity,
      long unitPriceUzs,
      long lineTotalUzs) {}

  /**
   * Writes the order, its first revision, its lines, the "created" event and the notification for
   * the shop.
   *
   * @param publicTokenHash SHA-256 of the token a guest later proves the order is theirs with
   */
  void createOrder(
      OrderReceipt receipt,
      Buyer buyer,
      Fulfillment fulfillment,
      List<NewOrderItem> items,
      String quoteHash,
      String publicTokenHash,
      Instant now);

  /** A guest's order, found by the hash of its public token. */
  Optional<OrderReceipt> findGuestOrder(String publicTokenHash);
}
