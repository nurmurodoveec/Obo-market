package uz.obo.platform.ordering.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class OrderProgressTest {

  private static final Set<OrderStatus> CLOSED =
      EnumSet.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED, OrderStatus.ISSUED);

  @ParameterizedTest
  @CsvSource({
    "NEW, STORE, CONFIRMED",
    "CONFIRMED, STORE, PREPARING",
    "PREPARING, STORE, READY",
    "READY, STORE, COMPLETED",
    "READY, PARKING, COMPLETED",
    "READY, TROLLEY, COMPLETED",
    "READY, DRIVER, DELIVERING",
    "DELIVERING, DRIVER, COMPLETED",
    "NEW, DRIVER, CONFIRMED",
  })
  void anOpenOrderHasOneNextStatus(OrderStatus current, DeliveryMethod delivery, OrderStatus next) {
    assertThat(OrderProgress.next(current, delivery)).contains(next);
  }

  @ParameterizedTest
  @EnumSource(
      value = OrderStatus.class,
      names = {"COMPLETED", "CANCELLED", "ISSUED", "PICKING"})
  void aClosedOrderAndOneBeingPickedHaveNone(OrderStatus current) {
    for (DeliveryMethod delivery : DeliveryMethod.values()) {
      assertThat(OrderProgress.next(current, delivery)).isEqualTo(Optional.empty());
    }
  }

  @ParameterizedTest
  @EnumSource(OrderStatus.class)
  void onlyCompletedCancelledAndIssuedAreClosed(OrderStatus status) {
    assertThat(OrderProgress.isClosed(status)).isEqualTo(CLOSED.contains(status));
  }

  @Test
  void anOpenOrderMayTakeItsNextStepOrBeCancelledAndNothingElse() {
    for (OrderStatus current : EnumSet.complementOf(EnumSet.copyOf(CLOSED))) {
      for (DeliveryMethod delivery : DeliveryMethod.values()) {
        Optional<OrderStatus> next = OrderProgress.next(current, delivery);
        for (OrderStatus wanted : OrderStatus.values()) {
          boolean expected = wanted == OrderStatus.CANCELLED || next.equals(Optional.of(wanted));
          assertThat(OrderProgress.allows(current, delivery, wanted))
              .as("%s (%s) -> %s", current, delivery, wanted)
              .isEqualTo(expected);
        }
      }
    }
  }
}
