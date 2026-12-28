package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An order as the staff who handle it see it: what the buyer sees, who placed it, every revision of
 * its lines and everything that happened to it. Nothing here is validated again: the record shows
 * what is stored.
 *
 * @param version grows by one with every change; a change must name the version it was made against
 * @param createdById the account that placed it; {@code null} for a guest
 * @param customer {@code null} when it was placed without a customer account
 * @param stockCommitted whether stock was set aside for it; only orders of the stock workflow
 * @param revisions newest first
 * @param events oldest first
 */
public record StaffOrder(
    OrderReceipt receipt,
    OrderOrigin origin,
    int currentRevision,
    int version,
    Instant updatedAt,
    String inventoryWorkflow,
    UUID createdById,
    OrderRecord.Delivery delivery,
    Customer customer,
    boolean stockCommitted,
    List<Allocation> allocations,
    List<Revision> revisions,
    List<Event> events) {

  public StaffOrder {
    allocations = List.copyOf(allocations);
    revisions = List.copyOf(revisions);
    events = List.copyOf(events);
  }

  /** The lines the order has now; none when its current revision was never written. */
  public List<Line> lines() {
    return revisions.stream()
        .filter(revision -> revision.revision() == currentRevision)
        .findFirst()
        .map(Revision::lines)
        .orElse(List.of());
  }

  /** Whether every line is fully gathered and says where from. */
  public boolean isPrepared() {
    List<Line> lines = lines();
    return !lines.isEmpty()
        && lines.stream()
            .allMatch(line ->
                line.line().fulfilledQuantity() == line.line().quantity()
                    && line.line().fulfillmentSource() != null);
  }

  /** The customer account an order belongs to. */
  public record Customer(UUID id, String displayName, String phone) {}

  /**
   * Who did something to an order.
   *
   * @param role {@code ADMIN}, {@code EMPLOYEE} or {@code CUSTOMER}
   * @param label the login, or the name of the customer or employee
   */
  public record Actor(UUID id, String role, String label) {}

  /** A line and its place in the order. */
  public record Line(int position, OrderRecord.Line line) {}

  /**
   * What a correction makes of one line.
   *
   * @param quantity how many are ordered now; none takes the line out of the order
   * @param fulfilledQuantity how many of them are gathered
   * @param fulfillmentSource {@code STORE}, {@code WAREHOUSE} or {@code BOTH}; {@code null} while
   *     nothing is gathered
   */
  public record LineChange(
      int position, int quantity, int fulfilledQuantity, String fulfillmentSource) {}

  /**
   * The lines of an order as they were after one change.
   *
   * @param actor who changed it; {@code null} for the first revision
   */
  public record Revision(
      int revision,
      long totalUzs,
      Actor actor,
      String reason,
      Instant createdAt,
      List<Line> lines) {
    public Revision {
      lines = List.copyOf(lines);
    }
  }

  /**
   * One thing that happened to an order.
   *
   * @param details whatever was recorded with it
   */
  public record Event(
      UUID id,
      String action,
      OrderStatus fromStatus,
      OrderStatus toStatus,
      Integer revision,
      String reason,
      Instant createdAt,
      Actor actor,
      Map<String, Object> details) {}

  /**
   * Stock set aside for one line, as recorded when it was.
   *
   * @param quantityPieces a whole number of pieces, as text
   * @param names the stock item's names when it was set aside
   */
  public record Allocation(
      int position,
      UUID stockItemId,
      UUID locationId,
      UUID productId,
      String quantityPieces,
      String code,
      String kind,
      Map<String, Object> names,
      String locationName) {}

  /**
   * An order in the staff's list.
   *
   * @param settlementMode {@code FULL}, {@code PARTIAL} or {@code CREDIT}; {@code null} until the
   *     order is settled
   * @param paidUzs the payments recorded for it, each as last corrected
   */
  public record Summary(
      OrderReceipt receipt,
      OrderOrigin origin,
      int version,
      Instant updatedAt,
      String inventoryWorkflow,
      Instant requestedAt,
      String contactName,
      String contactPhone,
      Customer customer,
      String settlementMode,
      java.math.BigInteger paidUzs) {}

  /** How many orders wait at each step, and how much customers owe. */
  public record Overview(
      long newOrders,
      long confirmedOrders,
      long preparingOrders,
      long readyOrders,
      long completedOrders,
      long customersWithDebt,
      String totalPermanentDebtUzs) {}
}
