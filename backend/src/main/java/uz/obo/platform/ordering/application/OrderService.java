package uz.obo.platform.ordering.application;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.error.RateLimitedException;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.application.Quoting.StoredRequest;
import uz.obo.platform.ordering.domain.Buyer;
import uz.obo.platform.ordering.domain.CartItem;
import uz.obo.platform.ordering.domain.CheckoutLimiter;
import uz.obo.platform.ordering.domain.CheckoutLimiter.Action;
import uz.obo.platform.ordering.domain.Fulfillment;
import uz.obo.platform.ordering.domain.OrderReceipt;
import uz.obo.platform.ordering.domain.OrderRepository;
import uz.obo.platform.ordering.domain.OrderRepository.NewOrderItem;
import uz.obo.platform.ordering.domain.OrderRepository.Remembered;
import uz.obo.platform.ordering.domain.StoredQuote;
import uz.obo.platform.payment.application.PaymentQr;

/**
 * Turns a quote into an order.
 *
 * <p>Three promises hold whatever the network does: a request repeated with the same key gets the
 * same answer and never a second order; a quote becomes at most one order; and the order is exactly
 * what the buyer was last shown, because the cart is priced again at the moment of ordering and any
 * difference sends a fresh quote back instead.
 */
@Service
public class OrderService {

  static final Duration PAYMENT_STEP_LIFETIME = Duration.ofHours(24);
  private static final int ORDER_CREATED = 201;
  private static final int PAYMENT_OPENED = 202;
  private static final long RETRY_AFTER_SECONDS = 60;

  private final OrderRepository orders;
  private final Quoting quoting;
  private final PaymentQr paymentQr;
  private final CheckoutLimiter limiter;
  private final SerializableTransactions transactions;
  private final JsonMapper json;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public OrderService(
      OrderRepository orders,
      Quoting quoting,
      PaymentQr paymentQr,
      CheckoutLimiter limiter,
      SerializableTransactions transactions,
      JsonMapper json,
      Clock clock) {
    this.orders = orders;
    this.quoting = quoting;
    this.paymentQr = paymentQr;
    this.limiter = limiter;
    this.transactions = transactions;
    this.json = json;
    this.clock = clock;
  }

  /**
   * Submits a quote.
   *
   * @param admission who is submitting, already admitted for {@link Action#SUBMIT}
   * @param quoteToken the token the quote came with
   * @param requestKey chosen by the browser for this attempt; a retry reuses it
   * @param paymentRequired the buyer expects to pay by the payment QR, so an order must not be
   *     created without that step
   */
  public SubmitResult submit(
      Admission admission, String quoteToken, String requestKey, boolean paymentRequired) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    String quoteHash = Tokens.sha256(quoteToken);
    return transactions.run(() -> {
      Buyer buyer = quoting.resolve(admission, now);
      if (paymentRequired && !(buyer instanceof Buyer.Customer)) {
        throw new ApplicationException(
            ErrorCode.FORBIDDEN, "Sign in as a customer to use the payment QR");
      }
      String scope =
          switch (buyer) {
            case Buyer.Customer customer -> "p5:customer:" + customer.userId();
            case Buyer.Guest guest -> "p5:guest:" + guest.contextHash();
          };
      String requestHash = Tokens.sha256("{\"quoteTokenHash\":\"" + quoteHash + "\"}");
      // The same attempt arriving twice at once is handled one after the other.
      orders.lock(scope + ":" + requestKey);
      Optional<Remembered> earlier = orders.findRemembered(scope, requestKey);
      if (earlier.isPresent()) {
        return repeat(earlier.get(), requestHash, admission, requestKey, paymentRequired);
      }

      StoredQuote stored =
          orders
              .lockQuote(quoteHash)
              .filter(quote -> quote.belongsTo(buyer))
              .orElseThrow(() -> new ApplicationException(ErrorCode.NOT_FOUND));
      Memory memory = new Memory(scope, requestKey, requestHash, buyer, now);

      if (buyer instanceof Buyer.Customer customer) {
        // One payment step at a time per customer.
        orders.lock("payment-checkout:" + customer.customerId());
        Optional<UUID> open = orders.paymentCheckoutForQuote(customer.customerId(), quoteHash);
        if (open.isEmpty() && stored.expiresAt().isAfter(now)) {
          open = orders.openPaymentCheckout(customer.customerId(), now);
        }
        if (open.isPresent()) {
          return memory.payment(open.get(), false);
        }
      }
      if (orders.orderExistsForQuote(quoteHash)) {
        throw new ApplicationException(ErrorCode.QUOTE_USED);
      }
      if (!stored.isLiveAt(now)) {
        throw new ApplicationException(ErrorCode.QUOTE_EXPIRED);
      }

      StoredRequest request = quoting.restore(stored.requestJson());
      List<CartItem> cart = request.cart();
      CheckoutQuote current =
          quoting.price(cart, Optional.ofNullable(request.fulfillment()), buyer);
      Optional<UUID> qrAsset =
          buyer instanceof Buyer.Customer
              ? paymentQr.active().map(PaymentQr.ActiveQr::id)
              : Optional.empty();
      if (paymentRequired && qrAsset.isEmpty()) {
        throw new ApplicationException(ErrorCode.PAYMENT_QR_UNAVAILABLE);
      }
      // A payment finished after this quote was made means the quote is from a stale tab.
      boolean staleTab =
          buyer instanceof Buyer.Customer customer
              && orders.paymentFinalizedSince(customer.customerId(), stored.createdAt());
      if (staleTab || !sameQuote(current, stored.snapshotJson())) {
        return new SubmitResult.Requote(quoting.save(buyer, cart, current, now));
      }
      if (!current.canSubmit() || current.fulfillment() == null) {
        throw new ApplicationException(ErrorCode.QUOTE_INVALID);
      }

      UUID id = UUID.randomUUID();
      if (qrAsset.isPresent() && buyer instanceof Buyer.Customer customer) {
        orders.createPaymentCheckout(
            id,
            OrderReceipt.numberOf(id),
            customer.customerId(),
            quoteHash,
            qrAsset.get(),
            json.writeValueAsString(current),
            now,
            now.plus(PAYMENT_STEP_LIFETIME));
        return memory.payment(id, true);
      }
      Fulfillment fulfillment = current.fulfillment().toFulfillment();
      OrderReceipt receipt =
          OrderReceipt.placed(
              id, Long.parseLong(current.totalUzs()), fulfillment.deliveryMethod(), now);
      // A guest's token is derived, so a retry can be given it again; a customer's is never shown.
      String publicToken =
          buyer instanceof Buyer.Guest
              ? guestToken(admission.secret(), requestKey, id)
              : Tokens.generate(random);
      orders.createOrder(
          receipt,
          buyer,
          fulfillment,
          current.items().stream().map(OrderService::line).toList(),
          quoteHash,
          Tokens.sha256(publicToken),
          now);
      OrderView order = OrderView.of(receipt, null);
      memory.order(order);
      return new SubmitResult.Placed(
          buyer instanceof Buyer.Guest ? order.withPublicToken(publicToken) : order, true);
    });
  }

  /** Counts one look-up of a guest order against the client's address. */
  public void countGuestLookup(String clientAddress) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    if (!limiter.allow(Action.PUBLIC, clientAddress, null, now)) {
      throw new RateLimitedException(RETRY_AFTER_SECONDS, "Checkout is temporarily rate limited");
    }
  }

  /**
   * A guest's order, found by the token they were given when they placed it.
   *
   * @return the order as it is now, without the token
   */
  public OrderView guestOrder(String publicToken) {
    return transactions.run(() ->
        orders
            .findGuestOrder(Tokens.sha256(publicToken))
            .map(receipt -> OrderView.of(receipt, null))
            .orElseThrow(() -> new ApplicationException(ErrorCode.NOT_FOUND)));
  }

  /** The answer already given to this request key. */
  private SubmitResult repeat(
      Remembered earlier,
      String requestHash,
      Admission admission,
      String requestKey,
      boolean paymentRequired) {
    if (!earlier.requestHash().equals(requestHash)) {
      throw new ApplicationException(ErrorCode.IDEMPOTENCY_CONFLICT);
    }
    if (!earlier.completed()) {
      throw new ApplicationException(ErrorCode.ORDER_BUSY, "Retry the same checkout request");
    }
    try {
      if (earlier.responseCode() == PAYMENT_OPENED) {
        JsonNode paymentId = json.readTree(earlier.responseJson()).path("paymentId");
        return new SubmitResult.PaymentRequired(UUID.fromString(paymentId.asString()), false);
      }
      if (paymentRequired) {
        throw new ApplicationException(ErrorCode.PAYMENT_QR_UNAVAILABLE);
      }
      OrderView order = json.readValue(earlier.responseJson(), OrderView.class);
      return new SubmitResult.Placed(
          admission.customer()
              ? order.withPublicToken(null)
              : order.withPublicToken(guestToken(admission.secret(), requestKey, order.id())),
          false);
    } catch (JacksonException | IllegalArgumentException unreadable) {
      throw new IllegalStateException("A remembered checkout answer cannot be read", unreadable);
    }
  }

  /** Remembers the answer to this request key, inside the same transaction as the answer. */
  private final class Memory {

    private final String scope;
    private final String requestKey;
    private final String requestHash;
    private final UUID actorId;
    private final Instant now;

    Memory(String scope, String requestKey, String requestHash, Buyer buyer, Instant now) {
      this.scope = scope;
      this.requestKey = requestKey;
      this.requestHash = requestHash;
      this.actorId = buyer instanceof Buyer.Customer customer ? customer.userId() : null;
      this.now = now;
    }

    SubmitResult payment(UUID paymentId, boolean created) {
      remember(PAYMENT_OPENED, json.writeValueAsString(Map.of("paymentId", paymentId)));
      return new SubmitResult.PaymentRequired(paymentId, created);
    }

    void order(OrderView order) {
      remember(ORDER_CREATED, json.writeValueAsString(order));
    }

    private void remember(int responseCode, String responseJson) {
      orders.remember(scope, requestKey, requestHash, actorId, responseCode, responseJson, now);
    }
  }

  /** Whether today's quote is, field for field, the one the buyer was shown. */
  private boolean sameQuote(CheckoutQuote current, String snapshotJson) {
    try {
      return json.valueToTree(current).equals(json.readTree(snapshotJson));
    } catch (JacksonException unreadable) {
      return false;
    }
  }

  static NewOrderItem line(CheckoutQuote.Item item) {
    return new NewOrderItem(
        item.productId(),
        item.sku(),
        item.nameRu(),
        item.nameUz(),
        item.packType(),
        item.piecesPerBox(),
        item.blocksPerBox(),
        item.piecesPerBlock(),
        item.unit(),
        item.quantity(),
        Long.parseLong(item.unitPriceUzs()),
        Long.parseLong(item.lineTotalUzs()));
  }

  /**
   * The token that lets a guest see their order again. Only the browser holding the checkout
   * context that placed the order can derive it.
   */
  static String guestToken(String contextToken, String requestKey, UUID orderId) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(contextToken.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] digest =
          mac.doFinal(
              ("obo:guest-order-success:v1\0" + requestKey + "\0" + orderId)
                  .getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
