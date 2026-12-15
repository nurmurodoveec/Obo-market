package uz.obo.platform.ordering.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderServiceTest {

  private static final UUID ORDER = UUID.fromString("5b000000-0000-4000-8000-0000000000aa");
  private static final String KEY = "0f0e0d0c-0b0a-4908-8706-050403020100";

  /** The expected value was computed with Node's crypto module, as the running system does. */
  @Test
  void aGuestsOrderTokenIsDerivedExactlyAsTheRunningSystemDerivesIt() {
    assertThat(OrderService.guestToken("g".repeat(43), KEY, ORDER))
        .isEqualTo("X6ENLD-V1Quq4KaCI_NiVMr1aHBAMFKMMBeofij4Tfw");
  }

  @Test
  void theTokenBelongsToOneContextOneAttemptAndOneOrder() {
    String token = OrderService.guestToken("g".repeat(43), KEY, ORDER);

    assertThat(OrderService.guestToken("h".repeat(43), KEY, ORDER)).isNotEqualTo(token);
    assertThat(OrderService.guestToken("g".repeat(43), KEY.replace('0', '1'), ORDER))
        .isNotEqualTo(token);
    assertThat(OrderService.guestToken("g".repeat(43), KEY, UUID.randomUUID())).isNotEqualTo(token);
  }
}
