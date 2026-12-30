package uz.obo.platform.payment.application;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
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
   * A debt from before these records, or an adjustment of what a customer owes.
   *
   * @param expectedVersion the version of the customer's account the decision was made on
   * @param amountUzs above nothing when the customer owes more, below when less
   */
  public record Movement(UUID operationId, int expectedVersion, long amountUzs, String reason) {}

  /**
   * A payment of what a customer owes.
   *
   * @param orderId the order it is counted towards; {@code null} for none
   * @param receivedAtText when the money was received, as it was sent
   * @param reason {@code null} for none
   */
  public record DebtPayment(
      UUID operationId,
      int expectedVersion,
      long amountUzs,
      Finance.PaymentMethod method,
      String receivedAtText,
      Instant receivedAt,
      String reason,
      UUID orderId) {}

  /**
   * What a payment really was.
   *
   * @param expectedVersion the version of the customer's account, or of the order for a guest's
   *     payment, the decision was made on
   * @param expectedCorrectionRevision the number of the payment's newest correction then; 0 for
   *     none
   */
  public record Correction(
      UUID operationId,
      int expectedVersion,
      int expectedCorrectionRevision,
      long amountUzs,
      Finance.PaymentMethod method,
      String receivedAtText,
      Instant receivedAt,
      String reason) {}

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
   * Records what a customer owed before these records began. Once per customer.
   *
   * @throws ApplicationException {@code NOT_FOUND}; {@code FINANCE_STALE} when the account changed
   *     since the decision; {@code OPENING_EXISTS}; {@code MONEY_OVERFLOW}
   */
  public Finance.Receipt opening(AuthenticatedSession session, UUID customerId, Movement opening) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    return recorded(
        session,
        opening.operationId(),
        instructions("OPENING", customerId, movementInput(opening)),
        now,
        admin -> {
          lockedCustomer(customerId, opening.expectedVersion());
          if (records.openingRecorded(customerId)) {
            throw new ApplicationException(ErrorCode.OPENING_EXISTS);
          }
          BigInteger balance = sound(records.balance(customerId));
          moved(balance, opening.amountUzs());
          records.move(
              movement(Finance.OperationKind.OPENING, customerId, opening, balance, admin, now));
          return new Finance.Receipt(
              opening.operationId(), Finance.OperationKind.OPENING, customerId, null, null, null);
        });
  }

  /**
   * Raises or lowers what a customer owes, for a reason.
   *
   * @throws ApplicationException {@code NOT_FOUND}; {@code FINANCE_STALE}; {@code OVERPAYMENT} when
   *     the customer would owe less than nothing; {@code MONEY_OVERFLOW}
   */
  public Finance.Receipt adjust(AuthenticatedSession session, UUID customerId, Movement change) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    return recorded(
        session,
        change.operationId(),
        instructions("ADJUSTMENT", customerId, movementInput(change)),
        now,
        admin -> {
          lockedCustomer(customerId, change.expectedVersion());
          BigInteger balance = sound(records.balance(customerId));
          moved(balance, change.amountUzs());
          records.move(
              movement(Finance.OperationKind.ADJUSTMENT, customerId, change, balance, admin, now));
          return new Finance.Receipt(
              change.operationId(), Finance.OperationKind.ADJUSTMENT, customerId, null, null, null);
        });
  }

  /**
   * Records money received towards what a customer owes, counted towards one of their recorded
   * orders when one is named.
   *
   * @throws ApplicationException {@code NOT_FOUND} for the customer or the order; {@code
   *     FINANCE_STALE}; {@code OVERPAYMENT} when it is more than the customer owes, or more than is
   *     still unpaid of the order; {@code PAYMENT_ORDER_INVALID} when the order is not this
   *     customer's, not completed or not recorded yet; {@code INVALID_PAYMENT_TIME}
   */
  public Finance.Receipt pay(AuthenticatedSession session, UUID customerId, DebtPayment payment) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    Map<String, Object> input = new TreeMap<>();
    input.put("amountUzs", Long.toString(payment.amountUzs()));
    input.put("confirmed", true);
    input.put("expectedVersion", payment.expectedVersion());
    input.put("method", payment.method().name());
    input.put("operationId", payment.operationId().toString());
    if (payment.orderId() != null) {
      input.put("orderId", payment.orderId().toString());
    }
    if (payment.reason() != null) {
      input.put("reason", payment.reason());
    }
    input.put("receivedAt", payment.receivedAtText());
    return recorded(
        session,
        payment.operationId(),
        instructions("PAYMENT", customerId, input),
        now,
        admin -> {
          lockedCustomer(customerId, payment.expectedVersion());
          BigInteger balance = sound(records.balance(customerId));
          moved(balance, -payment.amountUzs());
          if (payment.orderId() != null) {
            Finance.OrderToSettle order = lockedOrder(payment.orderId());
            if (!customerId.equals(order.customerId())
                || !order.settled()
                || !order.status().equals(order.stockWorkflow() ? "ISSUED" : "COMPLETED")) {
              throw new ApplicationException(ErrorCode.PAYMENT_ORDER_INVALID);
            }
            BigInteger unpaid =
                BigInteger.valueOf(order.totalUzs()).subtract(records.paidFor(order.id()));
            if (BigInteger.valueOf(payment.amountUzs()).compareTo(unpaid) > 0) {
              throw new ApplicationException(
                  ErrorCode.OVERPAYMENT, "This amount exceeds the unallocated order debt");
            }
          }
          UUID id =
              records.pay(
                  new Finance.NewPayment(
                      payment.operationId(),
                      customerId,
                      payment.orderId(),
                      payment.amountUzs(),
                      payment.method(),
                      received(payment.receivedAt(), now),
                      payment.reason(),
                      balance,
                      admin,
                      now));
          return new Finance.Receipt(
              payment.operationId(),
              Finance.OperationKind.PAYMENT,
              customerId,
              payment.orderId(),
              id,
              null);
        });
  }

  /**
   * Records what a payment really was: its amount, how and when it was received. The payment stays
   * as it was written; the correction is what it counts as from then on, and a customer's debt
   * moves by the difference. A guest's payment keeps its amount.
   *
   * @throws ApplicationException {@code NOT_FOUND}; {@code FINANCE_STALE} when the account, the
   *     guest's order or the payment changed since the decision; {@code INVALID_PAYMENT_TIME};
   *     {@code GUEST_PAYMENT_CORRECTION_UNSUPPORTED}; {@code PAYMENT_UNCHANGED}; {@code
   *     OVERPAYMENT} when the order would be paid for more than it costs or the customer would owe
   *     less than nothing; {@code MONEY_OVERFLOW}
   */
  public Finance.Receipt correct(
      AuthenticatedSession session, UUID paymentId, Correction correction) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    Map<String, Object> input = new TreeMap<>();
    input.put("amountUzs", Long.toString(correction.amountUzs()));
    input.put("confirmed", true);
    input.put("expectedCorrectionRevision", correction.expectedCorrectionRevision());
    input.put("expectedVersion", correction.expectedVersion());
    input.put("method", correction.method().name());
    input.put("operationId", correction.operationId().toString());
    input.put("reason", correction.reason());
    input.put("receivedAt", correction.receivedAtText());
    return recorded(
        session,
        correction.operationId(),
        instructions("PAYMENT_CORRECTION", paymentId, input),
        now,
        admin -> {
          Finance.PaymentOwner owner =
              records.paymentOwner(paymentId).orElseThrow(FinanceService::notFound);
          if (owner.customerId() != null) {
            lockedCustomer(owner.customerId(), correction.expectedVersion());
          }
          Finance.OrderToSettle order =
              owner.orderId() == null ? null : lockedOrder(owner.orderId());
          if (owner.customerId() == null
              && (order == null || order.version() != correction.expectedVersion())) {
            throw new ApplicationException(
                ErrorCode.FINANCE_STALE, "The payment history changed; refresh before correcting");
          }
          Finance.PaymentToCorrect payment = records.lockPayment(paymentId);
          if (payment.revision() != correction.expectedCorrectionRevision()) {
            throw new ApplicationException(
                ErrorCode.FINANCE_STALE, "The payment has already been corrected");
          }
          long movement = payment.amountUzs() - correction.amountUzs();
          Instant receivedAt = received(correction.receivedAt(), now);
          if (payment.customerId() == null && movement != 0) {
            throw new ApplicationException(ErrorCode.GUEST_PAYMENT_CORRECTION_UNSUPPORTED);
          }
          if (movement == 0
              && correction.method() == payment.method()
              && receivedAt.equals(payment.receivedAt())) {
            throw new ApplicationException(ErrorCode.PAYMENT_UNCHANGED);
          }
          if (order != null
              && records
                      .paidFor(order.id())
                      .subtract(BigInteger.valueOf(movement))
                      .compareTo(BigInteger.valueOf(order.totalUzs()))
                  > 0) {
            throw new ApplicationException(
                ErrorCode.OVERPAYMENT, "The corrected payment would overpay this order");
          }
          BigInteger balance = null;
          if (payment.customerId() != null) {
            balance = sound(records.balance(payment.customerId()));
            moved(balance, movement);
          }
          UUID id =
              records.correct(
                  new Finance.NewCorrection(
                      correction.operationId(),
                      payment,
                      correction.amountUzs(),
                      correction.method(),
                      receivedAt,
                      correction.reason(),
                      movement,
                      balance,
                      admin,
                      now));
          return new Finance.Receipt(
              correction.operationId(),
              Finance.OperationKind.PAYMENT_CORRECTION,
              payment.customerId(),
              payment.orderId(),
              paymentId,
              id);
        });
  }

  private static Map<String, Object> movementInput(Movement movement) {
    Map<String, Object> input = new TreeMap<>();
    input.put("amountUzs", Long.toString(movement.amountUzs()));
    input.put("confirmed", true);
    input.put("expectedVersion", movement.expectedVersion());
    input.put("operationId", movement.operationId().toString());
    input.put("reason", movement.reason());
    return input;
  }

  private static Finance.NewMovement movement(
      Finance.OperationKind kind,
      UUID customerId,
      Movement movement,
      BigInteger balance,
      UUID admin,
      Instant now) {
    return new Finance.NewMovement(
        movement.operationId(),
        customerId,
        kind,
        movement.amountUzs(),
        movement.reason(),
        balance,
        admin,
        now);
  }

  /** The balance after a movement, which is neither below nothing nor more than can be kept. */
  private static void moved(BigInteger balance, long movementUzs) {
    BigInteger next = balance.add(BigInteger.valueOf(movementUzs));
    if (next.signum() < 0) {
      throw new ApplicationException(ErrorCode.OVERPAYMENT);
    }
    if (next.compareTo(LARGEST_AMOUNT) > 0) {
      throw new ApplicationException(
          ErrorCode.MONEY_OVERFLOW, "The customer balance exceeds the supported range");
    }
  }

  /** When money was received, to the millisecond; no later than a minute from now. */
  private static Instant received(Instant receivedAt, Instant now) {
    if (receivedAt.isAfter(now.plus(CLOCK_ALLOWANCE))) {
      throw new ApplicationException(ErrorCode.INVALID_PAYMENT_TIME);
    }
    return receivedAt.truncatedTo(ChronoUnit.MILLIS);
  }

  /**
   * Everything a request asks for, written the one way the API this one replaces writes it: JSON
   * with the keys in order and no space, so that the same request has the same hash in both.
   */
  private static String instructions(String kind, UUID id, Map<String, Object> input) {
    StringBuilder text = new StringBuilder("{\"id\":\"").append(id).append("\",\"input\":{");
    String separator = "";
    for (Map.Entry<String, Object> field : input.entrySet()) {
      text.append(separator).append('"').append(field.getKey()).append("\":");
      if (field.getValue() instanceof String value) {
        json(text, value);
      } else {
        text.append(field.getValue());
      }
      separator = ",";
    }
    return text.append("},\"kind\":\"").append(kind).append("\"}").toString();
  }

  /** A string as JSON.stringify writes it. Control characters never get here. */
  private static void json(StringBuilder text, String value) {
    text.append('"');
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '"' || c == '\\') {
        text.append('\\');
      }
      text.append(c);
    }
    text.append('"');
  }

  private Finance.OrderToSettle lockedOrder(UUID orderId) {
    Finance.OrderToSettle order = records.lockOrder(orderId).orElseThrow(FinanceService::notFound);
    if (order.version() == LAST_VERSION) {
      throw new ApplicationException(ErrorCode.ORDER_LIMIT);
    }
    return order;
  }

  /** The customer under lock, whose account is as the decision was made on. */
  private void lockedCustomer(UUID customerId, int expectedVersion) {
    Finance.Customer customer =
        records.lockCustomer(customerId).orElseThrow(FinanceService::notFound);
    if (customer.version() != expectedVersion) {
      throw new ApplicationException(ErrorCode.FINANCE_STALE);
    }
    if (customer.version() == LAST_VERSION) {
      throw new ApplicationException(ErrorCode.FINANCE_LIMIT);
    }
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
