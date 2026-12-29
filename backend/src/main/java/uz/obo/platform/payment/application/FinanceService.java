package uz.obo.platform.payment.application;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.StaffAccessService;
import uz.obo.platform.payment.domain.Finance;
import uz.obo.platform.payment.domain.FinanceRecords;

/**
 * Money received for orders and owed by customers, for the administrator: what each customer owes,
 * the movements of a customer's account, the payments, an order's payments, and recording a
 * completed order as paid for. Creating an order or handing it over records nothing here; only
 * these operations do.
 *
 * <p>Every recording carries a key of its own. The same key with the same instructions is answered
 * with what was recorded the first time, so a request that is sent again records nothing twice.
 */
@Service
public class FinanceService {

  private static final int LAST_VERSION = Integer.MAX_VALUE;
  private static final BigInteger LARGEST_AMOUNT = BigInteger.valueOf(Long.MAX_VALUE);
  private static final Duration CLOCK_ALLOWANCE = Duration.ofMinutes(1);
  private static final String NOT_FOUND = "The financial resource was not found";
  private static final String BALANCE_REVIEW = "The customer balance needs an authorized review";

  private final FinanceRecords records;
  private final StaffAccessService staff;
  private final SerializableTransactions transactions;
  private final Clock clock;

  FinanceService(
      FinanceRecords records,
      StaffAccessService staff,
      SerializableTransactions transactions,
      Clock clock) {
    this.records = records;
    this.staff = staff;
    this.transactions = transactions;
    this.clock = clock;
  }

  /** A customer's account: who, what they owe, and one page of its movements. */
  public record Account(
      Finance.Customer customer,
      BigInteger balanceUzs,
      boolean openingRecorded,
      PageResult<Finance.LedgerEntry> entries) {}

  /**
   * What recording an order as paid for takes.
   *
   * @param expectedVersion the version of the order the decision was made on
   * @param expectedRevision the revision whose total was agreed to
   * @param method how the money was received; {@code null} when nothing was paid
   * @param receivedAtText when, as it was sent; {@code null} when nothing was paid
   * @param receivedAt the same as a moment
   */
  public record Settlement(
      UUID operationId,
      int expectedVersion,
      int expectedRevision,
      Finance.SettlementMode mode,
      long paidUzs,
      Finance.PaymentMethod method,
      String receivedAtText,
      Instant receivedAt) {}

  /**
   * What an operation recorded, for a client that sent it and did not get the answer.
   *
   * @throws ApplicationException {@code NOT_FOUND} when this administrator recorded nothing under
   *     the key
   */
  public Finance.Receipt operation(AuthenticatedSession session, UUID operationId) {
    return transactions.run(
        () -> {
          UUID admin = staff.requireAdministrator(session.tokenHash()).userId();
          return records
              .remembered(scope(admin), operationId.toString())
              .filter(Finance.Remembered::completed)
              .map(Finance.Remembered::receipt)
              .orElseThrow(FinanceService::notFound);
        },
        FinanceService::busy);
  }

  /** Customers by name with what each owes. */
  public PageResult<Finance.CustomerBalance> customers(
      AuthenticatedSession session, Optional<String> search, PageQuery page) {
    return transactions.run(
        () -> {
          staff.requireAdministrator(session.tokenHash());
          PageResult<Finance.CustomerBalance> found = records.customers(search, page);
          found.items().forEach(customer -> sound(customer.balanceUzs()));
          return found;
        },
        FinanceService::busy);
  }

  /**
   * @param from movements recorded at this moment or later
   * @param to movements recorded before this moment
   * @throws ApplicationException {@code NOT_FOUND} when there is no such customer
   */
  public Account customer(
      AuthenticatedSession session,
      UUID customerId,
      Optional<Instant> from,
      Optional<Instant> to,
      PageQuery page) {
    return transactions.run(
        () -> {
          staff.requireAdministrator(session.tokenHash());
          Finance.Customer customer =
              records.customer(customerId).orElseThrow(FinanceService::notFound);
          BigInteger balance = sound(records.balance(customerId));
          return new Account(
              customer,
              balance,
              records.openingRecorded(customerId),
              records.ledger(customerId, from, to, page));
        },
        FinanceService::busy);
  }

  /** A customer's payments, oldest first; the bounds are on when each was recorded. */
  public PageResult<Finance.Payment> payments(
      AuthenticatedSession session,
      UUID customerId,
      Optional<Instant> from,
      Optional<Instant> to,
      PageQuery page) {
    return transactions.run(
        () -> {
          staff.requireAdministrator(session.tokenHash());
          records.customer(customerId).orElseThrow(FinanceService::notFound);
          return records.payments(customerId, from, to, page);
        },
        FinanceService::busy);
  }

  /**
   * @throws ApplicationException {@code NOT_FOUND} when there is no such order; {@code
   *     FINANCE_INTEGRITY} when more is recorded as paid for it than it costs
   */
  public Finance.OrderFinance order(AuthenticatedSession session, UUID orderId) {
    return transactions.run(
        () -> {
          staff.requireAdministrator(session.tokenHash());
          Finance.OrderFinance order = records.order(orderId).orElseThrow(FinanceService::notFound);
          if (order.paidUzs().compareTo(BigInteger.valueOf(order.totalUzs())) > 0) {
            throw new ApplicationException(ErrorCode.FINANCE_INTEGRITY);
          }
          return order;
        },
        FinanceService::busy);
  }

  /**
   * Records a completed order as paid for: in full, in part with the rest owed by the customer, or
   * all of it owed. An order is recorded once, at the total of the revision it was completed at.
   *
   * @throws ApplicationException {@code ORDER_STALE} when the order changed since the decision;
   *     {@code ORDER_NOT_COMPLETED}; {@code ORDER_SETTLED}; {@code FINANCE_LEGACY_REVIEW} when
   *     payments or movements are kept for the order already; {@code INVALID_SETTLEMENT} when the
   *     amount does not fit the mode; {@code GUEST_DEBT_FORBIDDEN} when a guest's order is not paid
   *     in full; {@code INVALID_PAYMENT_TIME} when the money is said to be received later than now
   */
  public Finance.Receipt settle(AuthenticatedSession session, UUID orderId, Settlement settlement) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    String instructions =
        "{\"id\":\""
            + orderId
            + "\",\"input\":{\"confirmed\":true,\"expectedRevision\":"
            + settlement.expectedRevision()
            + ",\"expectedVersion\":"
            + settlement.expectedVersion()
            + ",\"method\":"
            + quoted(settlement.method())
            + ",\"mode\":\""
            + settlement.mode()
            + "\",\"operationId\":\""
            + settlement.operationId()
            + "\",\"paidUzs\":\""
            + settlement.paidUzs()
            + "\",\"receivedAt\":"
            + quoted(settlement.receivedAtText())
            + "},\"kind\":\"SETTLEMENT\"}";
    return recorded(
        session,
        settlement.operationId(),
        instructions,
        now,
        admin -> {
          Optional<UUID> owner =
              records.orderCustomer(orderId).orElseThrow(FinanceService::notFound);
          owner.ifPresent(this::lockedCustomer);
          Finance.OrderToSettle order =
              records.lockOrder(orderId).orElseThrow(FinanceService::notFound);
          if (order.version() == LAST_VERSION) {
            throw new ApplicationException(ErrorCode.ORDER_LIMIT);
          }
          if (order.version() != settlement.expectedVersion()
              || order.currentRevision() != settlement.expectedRevision()) {
            throw new ApplicationException(
                ErrorCode.ORDER_STALE, "The order changed; review its approved total");
          }
          if (!order.status().equals(order.stockWorkflow() ? "ISSUED" : "COMPLETED")) {
            throw new ApplicationException(ErrorCode.ORDER_NOT_COMPLETED);
          }
          if (order.settled()) {
            throw new ApplicationException(ErrorCode.ORDER_SETTLED);
          }
          if (records.hasFinancialRecords(orderId)) {
            throw new ApplicationException(ErrorCode.FINANCE_LEGACY_REVIEW);
          }
          long paid = settlement.paidUzs();
          long owed = order.totalUzs() - paid;
          if (paid > order.totalUzs()
              || (settlement.mode() == Finance.SettlementMode.FULL && owed != 0)
              || (settlement.mode() == Finance.SettlementMode.PARTIAL
                  && (paid <= 0 || owed <= 0))) {
            throw new ApplicationException(ErrorCode.INVALID_SETTLEMENT);
          }
          if (order.customerId() == null && owed != 0) {
            throw new ApplicationException(ErrorCode.GUEST_DEBT_FORBIDDEN);
          }
          if (order.customerId() != null) {
            BigInteger balance = sound(records.balance(order.customerId()));
            if (balance.add(BigInteger.valueOf(owed)).compareTo(LARGEST_AMOUNT) > 0) {
              throw new ApplicationException(
                  ErrorCode.MONEY_OVERFLOW, "The customer balance exceeds the supported range");
            }
          }
          if (paid > 0 && settlement.receivedAt().isAfter(now.plus(CLOCK_ALLOWANCE))) {
            throw new ApplicationException(ErrorCode.INVALID_PAYMENT_TIME);
          }
          Optional<UUID> payment =
              records.settle(
                  new Finance.NewSettlement(
                      settlement.operationId(),
                      order,
                      settlement.mode(),
                      paid,
                      settlement.method(),
                      paid > 0 ? settlement.receivedAt().truncatedTo(ChronoUnit.MILLIS) : null,
                      admin,
                      now));
          return new Finance.Receipt(
              settlement.operationId(),
              Finance.OperationKind.SETTLEMENT,
              order.customerId(),
              orderId,
              payment.orElse(null),
              null);
        });
  }

  /**
   * Runs a recording once per key: the same key with the same instructions is answered with what
   * was recorded the first time.
   *
   * @param instructions everything the request asks for, written one way only
   */
  private Finance.Receipt recorded(
      AuthenticatedSession session,
      UUID operationId,
      String instructions,
      Instant now,
      Function<UUID, Finance.Receipt> recording) {
    return transactions.runAgainOnDuplicates(
        () -> {
          UUID admin = staff.requireAdministrator(session.tokenHash()).userId();
          String scope = scope(admin);
          String key = operationId.toString();
          String hash = Tokens.sha256(instructions);
          records.lockOperation(scope + ":" + key);
          Optional<Finance.Remembered> earlier = records.remembered(scope, key);
          if (earlier.isPresent()) {
            if (!earlier.get().requestHash().equals(hash)) {
              throw new ApplicationException(
                  ErrorCode.IDEMPOTENCY_CONFLICT,
                  "This operation key already belongs to different financial instructions");
            }
            if (!earlier.get().completed()) {
              throw new ApplicationException(
                  ErrorCode.FINANCE_BUSY, "Retry the same financial operation");
            }
            return earlier.get().receipt();
          }
          Finance.Receipt receipt = recording.apply(admin);
          records.remember(scope, key, hash, admin, receipt, now);
          return receipt;
        },
        FinanceService::busy);
  }

  private Finance.Customer lockedCustomer(UUID customerId) {
    Finance.Customer customer =
        records.lockCustomer(customerId).orElseThrow(FinanceService::notFound);
    if (customer.version() == LAST_VERSION) {
      throw new ApplicationException(ErrorCode.FINANCE_LIMIT);
    }
    return customer;
  }

  /** A balance as it can be: nothing owed to the customer, and no more than can be kept. */
  private static BigInteger sound(BigInteger balance) {
    if (balance.signum() < 0 || balance.compareTo(LARGEST_AMOUNT) > 0) {
      throw new ApplicationException(ErrorCode.FINANCE_INTEGRITY, BALANCE_REVIEW);
    }
    return balance;
  }

  /** The records one administrator's keys are kept under. */
  private static String scope(UUID administrator) {
    return "p7:finance:" + administrator;
  }

  private static String quoted(Object value) {
    return value == null ? "null" : "\"" + value + "\"";
  }

  private static ApplicationException notFound() {
    return new ApplicationException(ErrorCode.NOT_FOUND, NOT_FOUND);
  }

  private static ApplicationException busy() {
    return new ApplicationException(ErrorCode.FINANCE_BUSY);
  }
}
