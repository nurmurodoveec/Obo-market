package uz.obo.platform.ordering.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.domain.Buyer;
import uz.obo.platform.ordering.domain.OrderHistory;
import uz.obo.platform.ordering.domain.OrderRecord;
import uz.obo.platform.payment.application.PaymentQr;
import uz.obo.platform.payment.application.PaymentQr.ActiveQr;

/**
 * A customer's own orders: the list, one order as it was agreed, and the payment QR for an order
 * that can still be paid. Another customer's order does not exist for them.
 */
@Service
public class OrderHistoryService {

  private final OrderHistory history;
  private final Quoting quoting;
  private final PaymentQr paymentQr;
  private final SerializableTransactions transactions;
  private final Clock clock;

  public OrderHistoryService(
      OrderHistory history,
      Quoting quoting,
      PaymentQr paymentQr,
      SerializableTransactions transactions,
      Clock clock) {
    this.history = history;
    this.quoting = quoting;
    this.paymentQr = paymentQr;
    this.transactions = transactions;
    this.clock = clock;
  }

  /** The customer's orders, newest first. */
  public PageResult<OrderRecord.Summary> list(AuthenticatedSession session, PageQuery page) {
    Instant now = now();
    return transactions.run(() -> history.list(customerId(session, now), page));
  }

  public OrderRecord detail(AuthenticatedSession session, UUID orderId) {
    Instant now = now();
    return transactions.run(() -> {
      OrderRecord order =
          history
              .find(customerId(session, now), orderId)
              .orElseThrow(() -> new ApplicationException(ErrorCode.NOT_FOUND));
      if (order.lines().isEmpty()) {
        throw new ApplicationException(ErrorCode.ORDER_INTEGRITY);
      }
      return order;
    });
  }

  /**
   * Whether the shop's payment QR can be shown for this order, and why not if it cannot.
   *
   * @throws ApplicationException {@code NOT_FOUND} unless it is an order the customer placed
   *     themselves and that has not been cancelled
   */
  public PaymentQr.Status paymentQr(AuthenticatedSession session, UUID orderId) {
    Instant now = now();
    return transactions.run(() -> {
      requirePayable(session, orderId, now);
      return paymentQr.status();
    });
  }

  /**
   * The payment QR image for an order.
   *
   * @param assetId the image the browser was told to show; it must still be the active one
   */
  public ActiveQr paymentQrImage(AuthenticatedSession session, UUID orderId, UUID assetId) {
    Instant now = now();
    return transactions.run(() -> {
      requirePayable(session, orderId, now);
      return paymentQr
          .status()
          .qr()
          .filter(qr -> qr.id().equals(assetId))
          .orElseThrow(() -> new ApplicationException(ErrorCode.PAYMENT_QR_NOT_FOUND));
    });
  }

  private void requirePayable(AuthenticatedSession session, UUID orderId, Instant now) {
    if (!history.isPayable(customerId(session, now), orderId)) {
      throw new ApplicationException(ErrorCode.NOT_FOUND, "The order was not found");
    }
  }

  /** The signed-in customer as they are right now, their session locked until the end. */
  private UUID customerId(AuthenticatedSession session, Instant now) {
    if (quoting.resolve(new Admission(true, session.tokenHash()), now)
        instanceof Buyer.Customer customer) {
      return customer.customerId();
    }
    throw new ApplicationException(ErrorCode.NOT_FOUND);
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
