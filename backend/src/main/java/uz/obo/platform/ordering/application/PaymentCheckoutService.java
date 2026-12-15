package uz.obo.platform.ordering.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.error.RateLimitedException;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.domain.Buyer;
import uz.obo.platform.ordering.domain.CheckoutLimiter;
import uz.obo.platform.ordering.domain.CheckoutLimiter.Action;
import uz.obo.platform.ordering.domain.Fulfillment;
import uz.obo.platform.ordering.domain.OrderReceipt;
import uz.obo.platform.ordering.domain.OrderRepository;
import uz.obo.platform.ordering.domain.OrderStatus;
import uz.obo.platform.ordering.domain.PaymentCheckout;
import uz.obo.platform.ordering.domain.PaymentCheckout.Status;
import uz.obo.platform.payment.application.PaymentQr;
import uz.obo.platform.payment.application.PaymentQr.ActiveQr;

/**
 * The payment step of a customer's checkout: the customer is shown the shop's payment QR, pays, and
 * finishes the step, which creates the order from the quote they confirmed. The shop records the
 * payment itself afterwards; nothing here moves money.
 */
@Service
public class PaymentCheckoutService {

  private static final long RETRY_AFTER_SECONDS = 60;

  private final OrderRepository orders;
  private final Quoting quoting;
  private final PaymentQr paymentQr;
  private final CheckoutLimiter limiter;
  private final SerializableTransactions transactions;
  private final JsonMapper json;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public PaymentCheckoutService(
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
   * @param id the customer's open payment step, if they have one
   * @param qrEnabled whether a new checkout would go through the payment step
   */
  public record Current(Optional<UUID> id, boolean qrEnabled) {}

  public Current current(AuthenticatedSession session) {
    Instant now = now();
    return transactions.run(() -> {
      Buyer.Customer customer = customer(session, now);
      return new Current(
          orders.openPaymentCheckout(customer.customerId(), now), paymentQr.active().isPresent());
    });
  }

  /**
   * A payment step as its customer sees it.
   *
   * @param quote the confirmed quote, as stored
   * @param asset the QR image to pay with; empty unless the step is pending and that very image is
   *     still the shop's active payment QR
   */
  public record View(
      UUID id,
      String number,
      Instant createdAt,
      Instant expiresAt,
      Status status,
      JsonNode quote,
      Optional<ActiveQr> asset) {}

  /** The customer's own payment step; anyone else's does not exist for them. */
  public View view(AuthenticatedSession session, UUID id) {
    Instant now = now();
    return transactions.run(() -> {
      Buyer.Customer customer = customer(session, now);
      PaymentCheckout checkout = own(customer, id, false);
      Status status = checkout.statusAt(now);
      Optional<ActiveQr> asset =
          status == Status.PENDING
              ? paymentQr.active().filter(qr -> qr.id().equals(checkout.assetId()))
              : Optional.empty();
      return new View(
          checkout.id(),
          checkout.number(),
          checkout.createdAt(),
          checkout.expiresAt(),
          status,
          snapshot(checkout),
          asset);
    });
  }

  /**
   * The QR image of a pending payment step.
   *
   * @param assetId the image the browser was told to show; it must be the step's own image and
   *     still the shop's active payment QR
   */
  public ActiveQr pendingQr(AuthenticatedSession session, UUID id, UUID assetId) {
    Instant now = now();
    return transactions.run(() -> {
      Buyer.Customer customer = customer(session, now);
      return orders
          .findPaymentCheckout(customer.customerId(), id, false)
          .filter(checkout -> checkout.statusAt(now) == Status.PENDING)
          .filter(checkout -> checkout.assetId().equals(assetId))
          .flatMap(checkout -> paymentQr.active().filter(qr -> qr.id().equals(assetId)))
          .orElseThrow(() -> new ApplicationException(ErrorCode.PAYMENT_QR_NOT_FOUND));
    });
  }

  /** Counts one attempt to finish a payment step against the client address and the customer. */
  public void countFinalize(AuthenticatedSession session, String clientAddress) {
    Instant now = now();
    if (!limiter.allow(Action.SUBMIT, clientAddress, null, now)
        || !limiter.allow(Action.SUBMIT, null, session.userId().toString(), now)) {
      throw new RateLimitedException(RETRY_AFTER_SECONDS, "Checkout is temporarily rate limited");
    }
  }

  /**
   * Finishes a payment step: the order is created from the confirmed quote, with the step's id and
   * number. Finishing a step that is already finished returns its order again.
   */
  public OrderView finalize(AuthenticatedSession session, UUID id) {
    Instant now = now();
    return transactions.run(() -> {
      Buyer.Customer customer = customer(session, now);
      PaymentCheckout checkout = own(customer, id, true);
      Status status = checkout.statusAt(now);
      if (status == Status.FINALIZED) {
        return orders
            .findOrder(id)
            .map(order -> OrderView.of(order, null))
            .orElseThrow(() -> new ApplicationException(ErrorCode.ORDER_INTEGRITY));
      }
      if (status == Status.EXPIRED) {
        throw new ApplicationException(ErrorCode.PAYMENT_CHECKOUT_EXPIRED);
      }
      CheckoutQuote quote = confirmedQuote(checkout);
      Fulfillment fulfillment = quote.fulfillment().toFulfillment();
      OrderReceipt receipt =
          new OrderReceipt(
              checkout.id(),
              checkout.number(),
              Long.parseLong(quote.totalUzs()),
              fulfillment.deliveryMethod(),
              OrderStatus.NEW,
              now);
      orders.createOrder(
          receipt,
          customer,
          fulfillment,
          quote.items().stream().map(OrderService::line).toList(),
          checkout.quoteHash(),
          // Never shown: a customer finds the order in their account.
          Tokens.sha256(Tokens.generate(random)),
          now);
      orders.finalizePaymentCheckout(id, now);
      return OrderView.of(receipt, null);
    });
  }

  /** The signed-in customer as they are right now, their session locked until the end. */
  private Buyer.Customer customer(AuthenticatedSession session, Instant now) {
    if (quoting.resolve(new Admission(true, session.tokenHash()), now)
        instanceof Buyer.Customer customer) {
      return customer;
    }
    throw new ApplicationException(ErrorCode.NOT_FOUND);
  }

  private PaymentCheckout own(Buyer.Customer customer, UUID id, boolean forUpdate) {
    return orders
        .findPaymentCheckout(customer.customerId(), id, forUpdate)
        .orElseThrow(() -> new ApplicationException(ErrorCode.NOT_FOUND));
  }

  private JsonNode snapshot(PaymentCheckout checkout) {
    try {
      return json.readTree(checkout.snapshotJson());
    } catch (JacksonException unreadable) {
      throw new ApplicationException(ErrorCode.ORDER_INTEGRITY);
    }
  }

  /** The stored quote, which must still be one an order can be made from. */
  private CheckoutQuote confirmedQuote(PaymentCheckout checkout) {
    CheckoutQuote quote;
    try {
      quote = json.readValue(checkout.snapshotJson(), CheckoutQuote.class);
    } catch (JacksonException unreadable) {
      throw new ApplicationException(ErrorCode.ORDER_INTEGRITY);
    }
    if (!quote.canSubmit() || quote.fulfillment() == null) {
      throw new ApplicationException(ErrorCode.ORDER_INTEGRITY);
    }
    return quote;
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
