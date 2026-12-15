package uz.obo.platform.ordering.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderReceiptTest {

  @Test
  void aNewOrderIsNumberedAfterItsIdAndStartsAsNew() {
    UUID id = UUID.fromString("5b0000ab-0000-4000-8000-0000000000cd");

    OrderReceipt receipt =
        OrderReceipt.placed(
            id, 45_000, DeliveryMethod.STORE, Instant.parse("2026-12-15T10:00:00Z"));

    assertThat(receipt.number()).isEqualTo("OBO-5B0000AB0000400080000000000000CD");
    assertThat(receipt.status()).isEqualTo(OrderStatus.NEW);
    assertThat(receipt.totalUzs()).isEqualTo(45_000);
  }
}
