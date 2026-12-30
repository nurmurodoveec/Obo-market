package uz.obo.platform.payment.domain;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/** The records of money received and owed. */
public interface FinanceRecords {

  /** Makes every other request under the same name wait until this transaction ends. */
  void lockOperation(String name);

  Optional<Finance.Remembered> remembered(String scope, String key);

  void remember(
      String scope,
      String key,
      String requestHash,
      UUID actorId,
      Finance.Receipt receipt,
      Instant now);

  /**
   * Customers by name, with what each owes.
   *
   * @param search part of a name, in any letter case, or of a phone number
   */
  PageResult<Finance.CustomerBalance> customers(Optional<String> search, PageQuery page);

  Optional<Finance.Customer> customer(UUID id);

  /** The customer, with their row locked until the transaction ends. */
  Optional<Finance.Customer> lockCustomer(UUID id);

  /** The sum of every movement of the customer's account. */
  BigInteger balance(UUID customerId);

  boolean openingRecorded(UUID customerId);

  /**
   * The movements of a customer's account in the order they were recorded, each with the balance
   * after it counted over the whole account, whatever part of it is asked for.
   */
  PageResult<Finance.LedgerEntry> ledger(
      UUID customerId, Optional<Instant> from, Optional<Instant> to, PageQuery page);

  /** A customer's payments, oldest first. */
  PageResult<Finance.Payment> payments(
      UUID customerId, Optional<Instant> from, Optional<Instant> to, PageQuery page);

  Optional<Finance.OrderFinance> order(UUID orderId);

  /** Whose the order is: empty when there is no such order, a guest's order has no customer. */
  Optional<Optional<UUID>> orderCustomer(UUID orderId);

  /** The order, with its row locked until the transaction ends. */
  Optional<Finance.OrderToSettle> lockOrder(UUID orderId);

  /** Whether any payment or movement is kept for the order. */
  boolean hasFinancialRecords(UUID orderId);

  /**
   * Records an order as paid for: the payment if anything was paid, the charge if anything stays
   * owed, the settlement itself, the next version of the order and of the customer's account, and
   * the entry in the record of changes.
   *
   * @return the id of the payment; empty when nothing was paid
   */
  Optional<UUID> settle(Finance.NewSettlement settlement);

  /** What is counted as paid for the order: every payment as its newest correction says. */
  BigInteger paidFor(UUID orderId);

  /**
   * Records an opening debt or an adjustment: the movement, the next version of the customer's
   * account and the entry in the record of changes.
   */
  void move(Finance.NewMovement movement);

  /**
   * Records a payment of a debt: the payment, the movement that lowers the debt, the next version
   * of the customer's account and of the order it is counted towards, and the entry in the record
   * of changes.
   *
   * @return the id of the payment
   */
  UUID pay(Finance.NewPayment payment);

  Optional<Finance.PaymentOwner> paymentOwner(UUID paymentId);

  /** The payment as it counts now, with its row locked until the transaction ends. */
  Finance.PaymentToCorrect lockPayment(UUID paymentId);

  /**
   * Records what a payment really was: the adjustment of the customer's account when the amount
   * differs, the correction, the next version of the customer's account and of the order, and the
   * entry in the record of changes. The payment itself is never changed.
   *
   * @return the id of the correction
   */
  UUID correct(Finance.NewCorrection correction);
}
