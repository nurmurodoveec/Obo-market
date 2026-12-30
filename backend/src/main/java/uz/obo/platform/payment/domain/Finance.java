package uz.obo.platform.payment.domain;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What is kept about money received for orders and owed by customers, as it is read back. */
public final class Finance {

  private Finance() {}

  /** How an order was paid for when it was recorded. */
  public enum SettlementMode {
    /** Paid in full. */
    FULL,
    /** Part paid, the rest owed. */
    PARTIAL,
    /** Nothing paid, all of it owed. */
    CREDIT
  }

  public enum PaymentMethod {
    CASH,
    CARD,
    TRANSFER
  }

  /** What a recorded operation was. */
  public enum OperationKind {
    SETTLEMENT,
    OPENING,
    PAYMENT,
    ADJUSTMENT,
    PAYMENT_CORRECTION
  }

  /** The answer to a recorded operation, and to the same operation sent again. */
  public record Receipt(
      UUID operationId,
      OperationKind kind,
      UUID customerId,
      UUID orderId,
      UUID paymentId,
      UUID correctionId) {}

  /** An operation that was recorded before under the same key. */
  public record Remembered(String requestHash, boolean completed, Receipt receipt) {}

  /**
   * A customer as the finance pages name them.
   *
   * @param version the version of the customer's account; every recorded movement raises it
   */
  public record Customer(UUID id, String displayName, String phone, int version) {}

  /** A customer with what they owe; the sum of every movement of their account. */
  public record CustomerBalance(Customer customer, BigInteger balanceUzs) {}

  /** Who recorded something. */
  public record Actor(UUID id, String login) {}

  /** The order a movement belongs to. */
  public record OrderReference(UUID id, String number) {}

  /**
   * One movement of a customer's account.
   *
   * @param sequence the order movements were recorded in, across all customers
   * @param amountUzs above nothing when the customer owes more, below when less
   * @param balanceAfterUzs what the customer owed once this movement was recorded
   * @param order the order it belongs to; {@code null} for none
   */
  public record LedgerEntry(
      UUID id,
      long sequence,
      UUID operationId,
      String kind,
      long amountUzs,
      BigInteger balanceAfterUzs,
      Instant createdAt,
      String reason,
      Actor actor,
      OrderReference order,
      UUID paymentId) {}

  /** A correction of a payment: what it was really, and why. */
  public record PaymentCorrection(
      UUID id,
      int revision,
      long amountUzs,
      PaymentMethod method,
      Instant receivedAt,
      String reason,
      Instant createdAt,
      Actor actor) {}

  /**
   * A payment received.
   *
   * @param amountUzs as first recorded
   * @param receivedAt when the money was received, as first recorded; {@code null} for payments
   *     kept from before that was asked
   * @param corrections newest first; the newest says what the payment counts as
   */
  public record Payment(
      UUID id,
      UUID operationId,
      UUID orderId,
      long amountUzs,
      PaymentMethod method,
      Instant receivedAt,
      Instant recordedAt,
      Actor actor,
      List<PaymentCorrection> corrections) {

    public Payment {
      corrections = List.copyOf(corrections);
    }

    /** What the payment counts as now. */
    public long effectiveAmountUzs() {
      return corrections.isEmpty() ? amountUzs : corrections.get(0).amountUzs();
    }
  }

  /** How an order was recorded as paid for. */
  public record Settlement(
      UUID id,
      SettlementMode mode,
      int revision,
      long totalUzs,
      long initialPaidUzs,
      Instant settledAt,
      Actor actor) {}

  /**
   * An order as the finance pages show it.
   *
   * @param customerId {@code null} for a guest's order
   * @param customerVersion the version of the customer's account; {@code null} for a guest's order
   * @param settlement {@code null} until the order is recorded as paid for
   * @param payments oldest first
   */
  public record OrderFinance(
      UUID orderId,
      String number,
      String status,
      int version,
      int currentRevision,
      long totalUzs,
      UUID customerId,
      Integer customerVersion,
      Settlement settlement,
      List<Payment> payments) {

    public OrderFinance {
      payments = List.copyOf(payments);
    }

    public BigInteger paidUzs() {
      return payments.stream()
          .map(payment -> BigInteger.valueOf(payment.effectiveAmountUzs()))
          .reduce(BigInteger.ZERO, BigInteger::add);
    }
  }

  /**
   * An order under lock, as recording it as paid for needs it.
   *
   * @param customerId {@code null} for a guest's order
   * @param stockWorkflow whether the order is kept with stock records
   * @param settled whether it was recorded as paid for already
   */
  public record OrderToSettle(
      UUID id,
      int version,
      int currentRevision,
      String status,
      boolean stockWorkflow,
      long totalUzs,
      UUID customerId,
      boolean settled) {}

  /**
   * What recording an order as paid for writes.
   *
   * @param method how the money was received; {@code null} when nothing was
   * @param receivedAt when; {@code null} when nothing was
   */
  public record NewSettlement(
      UUID operationId,
      OrderToSettle order,
      SettlementMode mode,
      long paidUzs,
      PaymentMethod method,
      Instant receivedAt,
      UUID actorId,
      Instant now) {

    /** What stays owed. */
    public long chargedUzs() {
      return order.totalUzs() - paidUzs;
    }
  }

  /**
   * A movement of a customer's account that is neither a charge nor a payment: the debt from before
   * these records, or an adjustment.
   *
   * @param kind {@code OPENING} or {@code ADJUSTMENT}
   * @param amountUzs above nothing when the customer owes more, below when less
   * @param balanceBefore what the customer owed before it
   */
  public record NewMovement(
      UUID operationId,
      UUID customerId,
      OperationKind kind,
      long amountUzs,
      String reason,
      BigInteger balanceBefore,
      UUID actorId,
      Instant now) {}

  /**
   * A payment of what a customer owes.
   *
   * @param orderId the order it is counted towards; {@code null} for none
   * @param reason {@code null} for none
   * @param balanceBefore what the customer owed before it
   */
  public record NewPayment(
      UUID operationId,
      UUID customerId,
      UUID orderId,
      long amountUzs,
      PaymentMethod method,
      Instant receivedAt,
      String reason,
      BigInteger balanceBefore,
      UUID actorId,
      Instant now) {}

  /** Whose a payment is and what it was for; either may be {@code null}, not both. */
  public record PaymentOwner(UUID customerId, UUID orderId) {}

  /**
   * A payment under lock, as it counts now.
   *
   * @param revision the number of its newest correction; 0 when it was never corrected
   * @param receivedAt {@code null} for payments kept from before that was asked
   */
  public record PaymentToCorrect(
      UUID id,
      UUID customerId,
      UUID orderId,
      int revision,
      long amountUzs,
      PaymentMethod method,
      Instant receivedAt) {}

  /**
   * What a payment really was.
   *
   * @param movementUzs what the customer owes more (above nothing) or less by it
   * @param balanceBefore what the customer owed before it; {@code null} for a guest's payment
   */
  public record NewCorrection(
      UUID operationId,
      PaymentToCorrect payment,
      long amountUzs,
      PaymentMethod method,
      Instant receivedAt,
      String reason,
      long movementUzs,
      BigInteger balanceBefore,
      UUID actorId,
      Instant now) {}
}
