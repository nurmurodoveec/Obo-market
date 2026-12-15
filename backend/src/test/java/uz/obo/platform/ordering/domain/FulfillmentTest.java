package uz.obo.platform.ordering.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import org.junit.jupiter.api.Test;
import uz.obo.platform.common.error.ErrorCode;

class FulfillmentTest {

  @Test
  void collectingInTheShopNeedsOnlyAName() {
    Fulfillment fulfillment = input(DeliveryMethod.STORE, " Aziz ", null, null, null, null);

    assertThat(fulfillment.contactName()).isEqualTo("Aziz");
    assertThat(fulfillment.contactPhone()).isNull();
  }

  @Test
  void thePhoneIsKeptInItsStoredFormAndBlankAnswersCountAsNotGiven() {
    Fulfillment fulfillment = input(DeliveryMethod.STORE, "Aziz", "90 123-45-67", " ", "", "  ");

    assertThat(fulfillment.contactPhone()).isEqualTo("+998901234567");
    assertThat(fulfillment.carNumber()).isNull();
    assertThat(fulfillment.deliveryDetails()).isNull();
  }

  @Test
  void theCarParkNeedsAPhoneAndTheCarNumber() {
    assertThat(
            input(DeliveryMethod.PARKING, "Aziz", "901234567", "01 A 123 BC", null, null)
                .carNumber())
        .isEqualTo("01 A 123 BC");
    assertInvalid(() -> input(DeliveryMethod.PARKING, "Aziz", "901234567", null, null, null));
    assertInvalid(() -> input(DeliveryMethod.PARKING, "Aziz", null, "01 A 123 BC", null, null));
  }

  @Test
  void aDriverNeedsAPhoneAndAnAddress() {
    assertThat(
            input(DeliveryMethod.DRIVER, "Aziz", "901234567", null, "Chorsu, 12-do‘kon", null)
                .deliveryAddress())
        .isEqualTo("Chorsu, 12-do‘kon");
    assertInvalid(() -> input(DeliveryMethod.DRIVER, "Aziz", "901234567", null, null, null));
  }

  @Test
  void aTrolleyNeedsAPhoneOrAWayToFindTheBuyer() {
    assertThat(input(DeliveryMethod.TROLLEY, "Aziz", "901234567", null, null, null)).isNotNull();
    assertThat(input(DeliveryMethod.TROLLEY, "Aziz", null, null, null, "3-qator, ko‘k chodir"))
        .isNotNull();
    assertInvalid(() -> input(DeliveryMethod.TROLLEY, "Aziz", null, null, null, null));
  }

  @Test
  void detailsThatDoNotBelongToTheMethodAreDiscarded() {
    Fulfillment store =
        input(DeliveryMethod.STORE, "Aziz", null, "01 A 123 BC", "Chorsu", "qo‘shimcha");

    assertThat(store.carNumber()).isNull();
    assertThat(store.deliveryAddress()).isNull();
    assertThat(store.deliveryDetails()).isEqualTo("qo‘shimcha");
  }

  @Test
  void aNameIsRequiredAndTextIsBounded() {
    assertInvalid(() -> input(DeliveryMethod.STORE, "  ", null, null, null, null));
    assertInvalid(() -> input(DeliveryMethod.STORE, "a".repeat(161), null, null, null, null));
    assertInvalid(() -> input(DeliveryMethod.STORE, "Az\u0007iz", null, null, null, null));
    assertInvalid(() -> input(null, "Aziz", null, null, null, null));
  }

  @Test
  void aPhoneThatIsNotOneIsRefusedAsSuch() {
    assertFailsWith(
        ErrorCode.INVALID_PHONE,
        () -> input(DeliveryMethod.STORE, "Aziz", "+7 999 123 45 67", null, null, null));
  }

  private static Fulfillment input(
      DeliveryMethod method,
      String name,
      String phone,
      String car,
      String address,
      String details) {
    return Fulfillment.fromInput(method, name, phone, car, address, details, null, null);
  }

  private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
    assertFailsWith(ErrorCode.INVALID_REQUEST, action);
  }
}
