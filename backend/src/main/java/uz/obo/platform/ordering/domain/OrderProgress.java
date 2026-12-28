package uz.obo.platform.ordering.domain;

import java.util.Optional;

/**
 * The way an order moves from being placed to being handed over, for orders the shop gathers
 * without stock records: confirmed, gathered, ready, then either handed over at the shop or sent
 * with a driver and handed over there. An order can be cancelled at any step before the last.
 */
public final class OrderProgress {

  private OrderProgress() {}

  /** Whether nothing more can happen to an order in this status. */
  public static boolean isClosed(OrderStatus status) {
    return status == OrderStatus.COMPLETED
        || status == OrderStatus.CANCELLED
        || status == OrderStatus.ISSUED;
  }

  /**
   * The one status an order can move forward to.
   *
   * @return empty when it cannot move forward from where it is
   */
  public static Optional<OrderStatus> next(OrderStatus current, DeliveryMethod delivery) {
    return Optional.ofNullable(
        switch (current) {
          case NEW -> OrderStatus.CONFIRMED;
          case CONFIRMED -> OrderStatus.PREPARING;
          case PREPARING -> OrderStatus.READY;
          case READY ->
              delivery == DeliveryMethod.DRIVER ? OrderStatus.DELIVERING : OrderStatus.COMPLETED;
          case DELIVERING -> OrderStatus.COMPLETED;
          default -> null;
        });
  }

  /** Whether an open order may be given this status now: the next step, or cancelled. */
  public static boolean allows(OrderStatus current, DeliveryMethod delivery, OrderStatus wanted) {
    return wanted == OrderStatus.CANCELLED
        || next(current, delivery).filter(wanted::equals).isPresent();
  }
}
