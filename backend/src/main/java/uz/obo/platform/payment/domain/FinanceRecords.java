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
}
